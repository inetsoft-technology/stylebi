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
/**
 * Source guard: every embed element wraps its object in the same viz-modern / viz-dark / density
 * classes the portal and the embedded chart use, on the root and on the mini toolbar. The dark
 * chrome rules are keyed on those classes (the elements stylesheet scopes them under each tag), so
 * a component without them shows light chrome around a dark-marked dashboard object. A jsdom run
 * cannot show the stylesheet side, so the templates are read.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const dir = dirname(fileURLToPath(import.meta.url));
const kinds = ["chart", "table", "crosstab", "gauge", "image", "text"];
const bindings = [
   "[class.viz-modern]=",
   "[class.viz-dark]=",
   "[class.viz-density-dense]=",
   "[class.viz-density-compact]=",
   "[class.viz-density-comfortable]="
];

describe("embed elements carry the viz classes", () => {
   for(const kind of kinds) {
      const html = readFileSync(join(dir, kind, `embed-${kind}.component.html`), "utf-8");
      const toolbar = html.slice(html.indexOf("<mini-toolbar"), html.indexOf("</mini-toolbar>"));
      const root = html.slice(0, html.indexOf("@if"));

      it(`${kind}: root wrapper binds ${bindings.length} viz classes from vsObject`, () => {
         for(const b of bindings) {
            expect(root).toContain(b);
         }

         expect(root).toContain('[class.viz-dark]="vsObject?.vizDark"');
      });

      it(`${kind}: mini toolbar binds the same viz classes`, () => {
         expect(toolbar.length).toBeGreaterThan(0);

         for(const b of bindings) {
            expect(toolbar).toContain(b);
         }

         expect(toolbar).toContain('[class.viz-dark]="vsObject.vizDark"');
      });
   }
});
