/**
 * @fileoverview Generates the outlines of the rich title's icons from Tabler Icons. Run by hand
 * when the list in IconShape.java changes; the build only uses the output:
 *   core/src/main/resources/inetsoft/uql/viewsheet/internal/richtitle/icons.properties
 *
 * Usage: node web/scripts/rich-title-icons.mjs <modules-dir> <tabler-package-dir>
 *   <modules-dir>         a folder outside the repository, after
 *                         npm install paper-jsdom@0.17.1 paperjs-offset@2.2.2
 *   <tabler-package-dir>  the unpacked "package" folder of @tabler/icons@3.64.0
 */

import fs from "node:fs";
import { createRequire } from "node:module";
import path from "node:path";
import { fileURLToPath } from "node:url";

const TABLER_VERSION = "3.64.0";
const GRID = 24;
// a path whose ends are closer than this is a loop, in grid units
const SAME_POINT = 1e-3;

// the order of IconShape; a stored name never changes, so a renamed Tabler file is mapped here
const ICONS = [
   "mail", "message", "phone", "headset", "bell",
   "clock", "calendar",
   "coin", "currency-dollar", "credit-card", "receipt", "percentage",
   "user", "users", "user-plus",
   "shopping-cart", "package", "truck", "building-store", "tag",
   "star", "heart", "thumb-up", "trophy", "flag", "target",
   "circle-check", "circle-x", "alert-triangle", "info-circle", "lock",
   "eye", "click", "world", "briefcase", "bolt", "gauge", "chart-bar", "file-text",
   "clipboard-check"
];

const OUTPUT = path.resolve(
   path.dirname(fileURLToPath(import.meta.url)), "..", "..", "core", "src", "main", "resources",
   "inetsoft", "uql", "viewsheet", "internal", "richtitle", "icons.properties");

const [modulesDir, tablerDir] = process.argv.slice(2);

if(!modulesDir || !tablerDir) {
   console.error("usage: node rich-title-icons.mjs <modules-dir> <tabler-package-dir>");
   process.exit(2);
}

const tabler = JSON.parse(fs.readFileSync(path.join(tablerDir, "package.json"), "utf8"));

if(tabler.name !== "@tabler/icons" || tabler.version !== TABLER_VERSION) {
   console.error(`expected @tabler/icons ${TABLER_VERSION}, found ${tabler.name} ${tabler.version}`);
   process.exit(2);
}

const require = createRequire(path.resolve(modulesDir, "package.json"));
const paper = require("paper-jsdom");
const { PaperOffset } = require("paperjs-offset");
paper.setup(new paper.Size(GRID, GRID));

function leaves(item) {
   return item.children && !(item instanceof paper.CompoundPath) ?
      item.children.flatMap(leaves) : [item];
}

// an arc circle ends on its start point; joining the two keeps the last curve's handle
function closeLoops(item) {
   if(item instanceof paper.CompoundPath) {
      item.children.forEach(closeLoops);
   }
   else if(!item.closed && item.segments.length > 2 &&
      item.firstSegment.point.getDistance(item.lastSegment.point) < SAME_POINT)
   {
      item.firstSegment.handleIn = item.lastSegment.handleIn;
      item.lastSegment.remove();
      item.closed = true;
   }
}

// the icon's strokes as one filled path
function outline(svg) {
   if(/stroke-dasharray|opacity=|transform=|<linearGradient|<clipPath/.test(svg)) {
      throw new Error("only plain strokes and fills can be outlined");
   }

   paper.project.clear();
   const root = paper.project.importSVG(svg.replace(/currentColor/g, "#000"),
                                        { expandShapes: true, applyMatrix: true });
   let result = null;

   for(const item of leaves(root)) {
      if(!(item instanceof paper.PathItem)) {
         continue;
      }

      closeLoops(item);
      const parts = [];

      if(item.fillColor) {
         parts.push(item.clone({ insert: false }));
      }

      if(item.strokeColor && item.strokeWidth > 0) {
         parts.push(PaperOffset.offsetStroke(item, item.strokeWidth / 2,
                                             { cap: "round", join: "round", insert: false }));
      }

      for(const part of parts) {
         part.fillRule = "nonzero";
         result = result ? result.unite(part, { insert: false }) : part;
      }
   }

   if(!result) {
      throw new Error("nothing to outline");
   }

   return result;
}

function number(value) {
   const text = (Math.round(value * 1000) / 1000).toString();
   return text === "-0" ? "0" : text;
}

function point(p) {
   return `${number(p.x)} ${number(p.y)}`;
}

// absolute M, L, C and Z only, which every writer of the title draws
function pathData(item) {
   let data = "";

   // parsed again, so that it is always a compound path
   for(const loop of new paper.CompoundPath(item.pathData).children) {
      data += "M" + point(loop.firstSegment.point);

      for(const curve of loop.curves) {
         data += curve.isStraight() ? "L" + point(curve.point2) :
            "C" + [curve.point1.add(curve.handle1), curve.point2.add(curve.handle2), curve.point2]
               .map(point).join(" ");
      }

      data += "Z";
   }

   return data;
}

const lines = [
   "# The outlines of the rich title's icons on a 24 by 24 grid, filled by the non-zero rule.",
   "# Generated by web/scripts/rich-title-icons.mjs; do not edit.",
   `# From Tabler Icons ${TABLER_VERSION} (https://tabler.io/icons), MIT License,`,
   "# Copyright (c) 2020-2026 Paweł Kuna; see third-party-licenses.txt."
];

for(const name of ICONS) {
   const svg = fs.readFileSync(path.join(tablerDir, "icons", "outline", name + ".svg"), "utf8");

   try {
      lines.push(name + "=" + pathData(outline(svg)));
   }
   catch(ex) {
      throw new Error(`${name}: ${ex.message}`, { cause: ex });
   }
}

fs.mkdirSync(path.dirname(OUTPUT), { recursive: true });
fs.writeFileSync(OUTPUT, lines.join("\n") + "\n");
console.log(`${ICONS.length} icons written to ${OUTPUT}`);
