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
   { name: "bad", lightInk: "#b4561a", lightFill: "#fbe9dc", darkInk: "#e8954a", darkFill: "#463a31" },
   { name: "warning", lightInk: "#8a6d00", lightFill: "#fff4cc", darkInk: "#e0b93a", darkFill: "#463f26" },
   { name: "neutral", lightInk: "#444444", lightFill: "#eeeeee", darkInk: "#cccccc", darkFill: "#333333" },
   { name: "muted", lightInk: "#777777", lightFill: "#f4f4f4", darkInk: "#999999", darkFill: "#2b2b2b" }
];
