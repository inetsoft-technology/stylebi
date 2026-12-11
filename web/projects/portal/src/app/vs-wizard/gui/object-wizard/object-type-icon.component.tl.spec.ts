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

/**
 * ObjectTypeIcon — the icon source in the light and the dark shell (wizardIconSrc).
 */

import { render } from "@testing-library/angular";

import { ObjectTypeIcon } from "./object-type-icon.component";
import { GaugeFaceType } from "../../model/recommender/gauge-face-type";
import { VSFilterType } from "../../model/recommender/vs-filter-type";
import { VSSubType } from "../../model/recommender/vs-sub-type";

async function renderIcon(type: VSSubType) {
   const { container } = await render(ObjectTypeIcon, { inputs: { type } });
   const img = container.querySelector("img.object-icon");
   const box = container.querySelector(".object-icon-container");
   return { src: img.getAttribute("src"), title: box.getAttribute("title") };
}

const GAUGE = { type: GaugeFaceType.GAUGE_10120, classType: "GaugeFaceSubType" } as VSSubType;
const CALENDAR = { type: VSFilterType.CALENDAR, classType: "VSFilterSubType" } as VSSubType;

describe("ObjectTypeIcon — dark shell icon twins", () => {
   afterEach(() => document.documentElement.classList.remove("shell-dark"));

   it("shows the light gauge icon in the light shell", async () => {
      const { src, title } = await renderIcon(GAUGE);

      expect(src).toBe("assets/vs-wizard/gauge-10120.svg");
      expect(title).toBe("_#(js:Gauge)");
   });

   it("shows the twin in the dark shell", async () => {
      document.documentElement.classList.add("shell-dark");
      const { src, title } = await renderIcon(GAUGE);

      expect(src).toBe("assets/shell-dark/vs-wizard/gauge-10120-dark.svg");
      expect(title).toBe("_#(js:Gauge)");
   });

   it("keeps a clean icon's light file in the dark shell", async () => {
      document.documentElement.classList.add("shell-dark");
      const { src, title } = await renderIcon(CALENDAR);

      expect(src).toBe("assets/vs-wizard/calendar.svg");
      expect(title).toBe("_#(js:Calendar)");
   });
});
