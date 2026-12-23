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
import { FocusObjectEventModel } from "../../model/focus-object-event-model";
import { RichTitleLineModel, RichTitleModel, RichTitleRunModel } from "../../model/rich-title-model";
import { VSFormatModel } from "../../model/vs-format-model";
import { VSObjectModel } from "../../model/vs-object-model";
import { NavigationKeys } from "../navigation-keys";

const MAX_INFO_BUTTON = 24;

/** An object that can have a rich title: a chart or a table. */
export interface RichTitled extends VSObjectModel {
   richTitle?: RichTitleModel;
   titleFormat?: VSFormatModel;
}

/** An info button's box in the rich title's content box, and the row of its cell. */
export interface InfoBox {
   left: number;
   top: number;
   width: number;
   height: number;
   row: number;
}

export function isInfoRun(run: RichTitleRunModel): boolean {
   return run.kind === "symbol" && run.tooltip != null;
}

/**
 * An info run's button box in its line: the run's box grown to at most 24 px, centred on the
 * icon and kept inside the line.
 */
export function infoButtonBox(run: RichTitleRunModel, line: RichTitleLineModel):
   { left: number, top: number, width: number, height: number }
{
   const width = Math.max(run.width, Math.min(MAX_INFO_BUTTON, line.width));
   const height = Math.max(run.height, Math.min(MAX_INFO_BUTTON, line.height));
   const left = Math.min(Math.max(run.x + run.width / 2 - width / 2, 0),
                         Math.max(line.width - width, 0));
   const top = Math.min(Math.max(run.top + run.height / 2 - height / 2, 0),
                        Math.max(line.height - height, 0));
   return { left, top, width, height };
}

/** The title's info buttons in the content box, by row and then from the left. */
export function infoButtonBoxes(title: RichTitleModel | null): InfoBox[] {
   const boxes: InfoBox[] = [];

   for(const cell of title?.cells ?? []) {
      for(const line of cell.lines ?? []) {
         for(const run of line.runs ?? []) {
            if(isInfoRun(run)) {
               const box = infoButtonBox(run, line);
               boxes.push({
                  left: cell.x + line.x + box.left,
                  top: (title.offsetY ?? 0) + cell.y + line.top + box.top,
                  width: box.width,
                  height: box.height,
                  row: cell.row
               });
            }
         }
      }
   }

   return boxes.sort((a, b) => a.row - b.row || a.left - b.left);
}

/** How many info buttons an object's rich title has, 0 without one. */
export function infoButtonCount(object: VSObjectModel): number {
   return infoButtonBoxes((<RichTitled> object)?.richTitle).length;
}

/** Accessibility-mode Tab steps through a rich title's info buttons by index. */
export function focusInfoButton(container: HTMLElement | null | undefined, name: string,
                                data: FocusObjectEventModel): void
{
   if(!data || data.key != NavigationKeys.TAB && data.key != NavigationKeys.SHIFT_TAB) {
      return;
   }

   const buttons = container?.querySelectorAll<HTMLElement>("button.rich-title-info");

   // focus left the object: its info button hands focus to the viewer root so the next
   // Tab stays in the viewer's handler; without a viewer root it just blurs
   if(data.focused?.absoluteName != name) {
      const active = document.activeElement;

      if(buttons && Array.from(buttons).some(b => b === active)) {
         const root = container.closest<HTMLElement>(".viewer-root");

         if(root) {
            root.focus({ preventScroll: true });
         }
         else {
            (<HTMLElement> active).blur();
         }
      }

      return;
   }

   if(data.index >= 0) {
      buttons?.[data.index]?.focus();
   }
}

/**
 * The width of a rich lane's strip box, whose pill right-aligns inside it: the lane, or, while a
 * row 1 info button lies under the pill, up to the leftmost such button less the gap, never
 * narrower than the pill.
 *
 * @param insetLeft the rich title's content box left in the lane.
 */
export function richLaneToolbarWidth(laneWidth: number, pillWidth: number, buttons: InfoBox[],
                                     insetLeft: number, gap = 4): number
{
   let right = laneWidth;

   // each step strictly moves the pill left, until it is clear or at the lane's start
   while(right > pillWidth) {
      const pillLeft = right - pillWidth;
      let next = right;

      for(const button of buttons) {
         const left = insetLeft + button.left;

         if(button.row === 0 && left < right && left + button.width > pillLeft) {
            next = Math.min(next, left - gap);
         }
      }

      if(next === right) {
         break;
      }

      right = next;
   }

   return right < laneWidth ? Math.max(right, pillWidth) : laneWidth;
}

/** Where a rich title's content box starts in its title: inside the left border and padding. */
export function richTitleContentLeft(format: VSFormatModel): number {
   const border = /^\s*(\d+(?:\.\d+)?)px/.exec(format?.border?.left || "");
   return (border ? parseFloat(border[1]) : 0) + (format?.padding?.left ?? 0);
}
