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
 * FacePane (Feature #80673, shell dark phase 2, PR14): the pane carries the paper of the gauge's
 * dashboard (face-pane--classic / face-pane--dark, none for modern light), and each face sits in a
 * td cell, which is where the dark shell lays the paper (shell-dark-gauge-faces.spec.ts).
 */
import { render } from "@testing-library/angular";
import { FacePane } from "./face-pane.component";
import { FacePaneModel } from "../../data/vs/face-pane-model";

function createModel(): FacePaneModel {
   return { faceIds: ["1", "2", "3"], face: 2, faceType: 0 };
}

async function renderPane(inputs: { [key: string]: any } = {}) {
   return render(FacePane, {
      componentInputs: { model: createModel(), linkUri: "../", ...inputs },
   });
}

describe("FacePane (PR14)", () => {
   it("marks the pane with the dashboard's paper", async () => {
      const { container, fixture } = await renderPane();
      const pane = container.querySelector(".face-pane");
      const paper = (value: string) => {
         fixture.componentRef.setInput("dashboardPaper", value);
         fixture.detectChanges();
      };

      // the default, modern light: neither class
      expect(pane.classList.contains("face-pane--classic")).toBe(false);
      expect(pane.classList.contains("face-pane--dark")).toBe(false);

      paper("dark");
      expect(pane.classList.contains("face-pane--dark")).toBe(true);
      expect(pane.classList.contains("face-pane--classic")).toBe(false);

      paper("classic");
      expect(pane.classList.contains("face-pane--classic")).toBe(true);
      expect(pane.classList.contains("face-pane--dark")).toBe(false);
   });

   it("renders one td cell per face inside the container", async () => {
      const { container } = await renderPane();
      const cells = Array.from(container.querySelectorAll(".gauge-face-container > td"));

      expect(cells.length).toBe(3);
      cells.forEach((cell, i) => {
         const imgs = cell.querySelectorAll("img");
         expect(imgs.length).toBe(1);
         // jsdom's img.src is absolute, so read the attribute
         expect(imgs[0].getAttribute("src")).toBe(`../getFaceImage/0/${["1", "2", "3"][i]}`);
      });

      const selected = container.querySelectorAll(".gauge-face-container.bd-selected");
      expect(selected.length).toBe(1);
      expect(selected[0].querySelector("img").getAttribute("src")).toBe("../getFaceImage/0/2");
   });
});
