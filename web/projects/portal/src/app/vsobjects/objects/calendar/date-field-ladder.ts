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

/** Measures the width in px of a text at a font size and weight (injected, so it is testable). */
export type TextMeasure = (text: string, fontSize: number, fontWeight: number) => number;

export const ELLIPSIS = "\u2026";
export const LIVE_TEXT = "live";
/** below this box width the live pill is dropped */
export const PILL_MIN_BOX_WIDTH = 140;
/** the pill is dropped when keeping it leaves a summary region narrower than this */
export const MIN_SUMMARY_REGION = 24;
/** 6px margin, the 16px chevron and the 8px right padding */
const TAIL = 30;
const TITLE_MAX_SHARE = 0.38;

export interface LadderInput {
   boxWidth: number;
   /** the visible title, or null/"" when the title is hidden */
   title?: string | null;
   /** the quick range's name; set only while a live quick range is in effect (Date range) */
   quickName?: string | null;
   /** step 2: the dates in the control's own format ("" when nothing is selected) */
   longText: string;
   /** step 3: the compact range form, null when it does not apply */
   compactText?: string | null;
   /** the text of the join between the name and the dates, default " \u00B7 " */
   nameJoin?: string;
   /** true while a live quick range is in effect and the pill is wanted */
   live?: boolean;
   /** the placeholder shown when there is no selection */
   placeholder: string;
   measure: TextMeasure;
}

export interface LadderResult {
   /** 0 placeholder, 1 name and dates, 2 dates, 3 compact form, 4 cut with an ellipsis */
   step: 0 | 1 | 2 | 3 | 4;
   /** the text drawn in the summary */
   text: string;
   /** the full text for the tooltip and the accessible name, never cut */
   fullText: string;
   pillShown: boolean;
   /** the width left for the summary text, never negative */
   region: number;
   /** the width of the title block (0 when hidden) */
   titleBlock: number;
   /** the width the title text may take (capped at 38% of the box) */
   titleTextWidth: number;
   pillBlock: number;
}

/** The text width of the pill: 2 borders + 14 padding + the measured width of "live". */
export function pillWidth(measure: TextMeasure): number {
   return 16 + measure(LIVE_TEXT, 11, 600);
}

/** The block the pill takes: 6px margin plus the pill. */
export function pillBlock(measure: TextMeasure): number {
   return 6 + pillWidth(measure);
}

/** The block of the title: 10px left padding, the measured text (at most 38%), 8px margin. */
export function titleBlock(title: string | null | undefined, boxWidth: number,
                           measure: TextMeasure): {block: number, text: number}
{
   if(!title) {
      return {block: 0, text: 0};
   }

   const text = Math.min(measure(title, 11, 700), TITLE_MAX_SHARE * boxWidth);
   return {block: 10 + text + 8, text};
}

/** The longest prefix of the text that, followed by the ellipsis, fits; just the ellipsis if none. */
export function cutWithEllipsis(text: string, width: number, fontSize: number, fontWeight: number,
                                measure: TextMeasure): string
{
   if(measure(text, fontSize, fontWeight) <= width) {
      return text;
   }

   let lo = 0;
   let hi = text.length;

   while(lo < hi) {
      const mid = Math.ceil((lo + hi) / 2);

      if(measure(text.substring(0, mid).trimEnd() + ELLIPSIS, fontSize, fontWeight) <= width) {
         lo = mid;
      }
      else {
         hi = mid - 1;
      }
   }

   return lo === 0 ? ELLIPSIS : text.substring(0, lo).trimEnd() + ELLIPSIS;
}

/**
 * Chooses the summary text of the closed field: the first step that fits the region left after
 * the borders (2), the title block, the pill block and 30px of margin, chevron and padding.
 * The order in which text is given up as the box narrows: the quick range's name, then the long
 * form for the compact form, then characters. The pill is dropped (still announced) when the
 * box is narrower than 140px, or when keeping it would leave less than 24px.
 */
export function chooseSummary(input: LadderInput): LadderResult {
   const measure = input.measure;
   const title = titleBlock(input.title, input.boxWidth, measure);
   const wantPill = !!input.live && !!input.longText;
   const pb = pillBlock(measure);
   const base = input.boxWidth - 2 - title.block - TAIL;
   const pillShown = wantPill && input.boxWidth >= PILL_MIN_BOX_WIDTH &&
      base - pb >= MIN_SUMMARY_REGION;
   const region = Math.max(0, base - (pillShown ? pb : 0));
   const join = input.nameJoin == null ? " \u00B7 " : input.nameJoin;
   const result = (step: LadderResult["step"], text: string, fullText: string): LadderResult => ({
      step, text, fullText, pillShown, region, titleBlock: title.block,
      titleTextWidth: title.text, pillBlock: pillShown ? pb : 0
   });

   if(!input.longText) {
      return result(0, input.placeholder, input.placeholder);
   }

   const fits = (text: string) => measure(text, 11, 400) <= region;
   const named = input.quickName ? input.quickName + join + input.longText : null;
   const full = named || input.longText;

   if(named && fits(named)) {
      return result(1, named, full);
   }

   if(fits(input.longText)) {
      return result(2, input.longText, full);
   }

   if(input.compactText && fits(input.compactText)) {
      return result(3, input.compactText, full);
   }

   const last = input.compactText || input.longText;
   return result(4, cutWithEllipsis(last, region, 11, 400, measure), full);
}

/**
 * The accessible name of the closed box: the title then the full summary, or the title and "No
 * dates selected" when empty ("No dates selected" alone when the title is hidden).
 */
export function accessibleName(title: string | null | undefined, fullSummary: string,
                               noDates: string): string
{
   const body = fullSummary || noDates;
   return title ? title + ", " + body : body;
}
