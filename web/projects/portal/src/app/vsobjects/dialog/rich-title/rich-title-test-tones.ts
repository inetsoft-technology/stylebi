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
import { RichTitleTone } from "./rich-title-draft";

export const TONES: RichTitleTone[] = [
   { name: "good", lightInk: "#19766d", lightFill: "#e0f5f3", darkInk: "#3fbfb2", darkFill: "#2a4344" },
   { name: "bad", lightInk: "#9d5817", lightFill: "#fbeee2", darkInk: "#e8954a", darkFill: "#463a31" },
   { name: "warning", lightInk: "#7d6200", lightFill: "#fbf1cc", darkInk: "#e8c547", darkFill: "#46412f" },
   { name: "neutral", lightInk: "#555555", lightFill: "#dedcd8", darkInk: "#cac4d0", darkFill: "#47454c" },
   { name: "muted", lightInk: "#646464", lightFill: "#e4e3e0", darkInk: "#a8a5ad", darkFill: "#3d3b41" }
];
