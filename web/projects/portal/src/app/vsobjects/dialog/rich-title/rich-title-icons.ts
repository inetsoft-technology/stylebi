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
// a catalog key can't be put together at run time, so each is written out
const ICON_LABELS: Record<string, string> = {
   mail: "_#(js:richTitle.icon.mail)",
   message: "_#(js:richTitle.icon.message)",
   phone: "_#(js:richTitle.icon.phone)",
   headset: "_#(js:richTitle.icon.headset)",
   bell: "_#(js:richTitle.icon.bell)",
   clock: "_#(js:richTitle.icon.clock)",
   calendar: "_#(js:richTitle.icon.calendar)",
   coin: "_#(js:richTitle.icon.coin)",
   "currency-dollar": "_#(js:richTitle.icon.currency-dollar)",
   "credit-card": "_#(js:richTitle.icon.credit-card)",
   receipt: "_#(js:richTitle.icon.receipt)",
   percentage: "_#(js:richTitle.icon.percentage)",
   user: "_#(js:richTitle.icon.user)",
   users: "_#(js:richTitle.icon.users)",
   "user-plus": "_#(js:richTitle.icon.user-plus)",
   "shopping-cart": "_#(js:richTitle.icon.shopping-cart)",
   package: "_#(js:richTitle.icon.package)",
   truck: "_#(js:richTitle.icon.truck)",
   "building-store": "_#(js:richTitle.icon.building-store)",
   tag: "_#(js:richTitle.icon.tag)",
   star: "_#(js:richTitle.icon.star)",
   heart: "_#(js:richTitle.icon.heart)",
   "thumb-up": "_#(js:richTitle.icon.thumb-up)",
   trophy: "_#(js:richTitle.icon.trophy)",
   flag: "_#(js:richTitle.icon.flag)",
   target: "_#(js:richTitle.icon.target)",
   "circle-check": "_#(js:richTitle.icon.circle-check)",
   "circle-x": "_#(js:richTitle.icon.circle-x)",
   "alert-triangle": "_#(js:richTitle.icon.alert-triangle)",
   "info-circle": "_#(js:richTitle.icon.info-circle)",
   lock: "_#(js:richTitle.icon.lock)",
   eye: "_#(js:richTitle.icon.eye)",
   click: "_#(js:richTitle.icon.click)",
   world: "_#(js:richTitle.icon.world)",
   briefcase: "_#(js:richTitle.icon.briefcase)",
   bolt: "_#(js:richTitle.icon.bolt)",
   gauge: "_#(js:richTitle.icon.gauge)",
   "chart-bar": "_#(js:richTitle.icon.chart-bar)",
   "file-text": "_#(js:richTitle.icon.file-text)",
   "clipboard-check": "_#(js:richTitle.icon.clipboard-check)"
};

/** The icons' stored names in the server's order. */
export const ICON_NAMES = Object.keys(ICON_LABELS);

/** What the dialog calls an icon; one it doesn't know goes by its stored name. */
export function iconLabel(name: string | null | undefined): string {
   return name != null && Object.hasOwn(ICON_LABELS, name) ? ICON_LABELS[name] : name ?? "";
}
