/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

const gulp = require("gulp");
const concat = require("gulp-concat");
const sass = require("gulp-dart-sass");
const postcss = require("gulp-postcss");
const replace = require("gulp-replace");
const cssnano = require("cssnano");
const through = require("through2");
const glob = require("glob");
const path = require("path");
const requireNonEmptyStream = require("./require-non-empty-stream");
const { verifyClassicScriptBundle } = require("./verify-classic-script");
const { rebundleMainForClassicScript } = require("./esbuild-classic-script-rebundle");

const NG_VIEWER_ELEMENT_DIR = "target/generated-resources/ng/inetsoft/web/resources/viewer-element";
const REBUNDLE_DIR = "target/generated-resources/gulp/tmp/viewer-element";
const APP_DIR = "target/generated-resources/gulp/inetsoft/web/resources/app";

// The esbuild @angular/build:application builder hashes output filenames as "<name>-<HASH>.js".
// main-*.js is taken from REBUNDLE_DIR, not from the ng output: it is the esbuild re-bundled
// copy (see viewer-element:scripts:bundle-main), in which every chunk-*.js it imports is inlined
// rather than left as a dangling cross-file `import`.
const scriptFiles = [
   `${NG_VIEWER_ELEMENT_DIR}/polyfills-*.js`,
   `${NG_VIEWER_ELEMENT_DIR}/scripts-*.js`,
   `${REBUNDLE_DIR}/main-*.js`
];

const cssFiles = [
   "target/generated-resources/gulp/inetsoft/web/resources/app/global.css",
   `${NG_VIEWER_ELEMENT_DIR}/styles-*.css`
];

// Wrap each file's content in an IIFE to prevent variable name collisions.
// Use .call(window) so that UMD libraries (e.g. tern) that rely on `this`
// pointing to the global object still work in strict-mode Angular bundles, and so that `this`
// is the same whether viewer-element.js is loaded as a classic script or as a module.
const wrapInIIFE = function() {
   return through.obj(function(file, encoding, callback) {
      if(file.isBuffer()) {
         const content = file.contents.toString(encoding);
         file.contents = Buffer.from(`(function(){\n${content}\n}).call(window);\n`, encoding);
      }
      callback(null, file);
   });
};

// See elements.js's identical task for the full explanation.
gulp.task("viewer-element:scripts:bundle-main", function (callback) {
   rebundleMainForClassicScript(NG_VIEWER_ELEMENT_DIR, REBUNDLE_DIR);
   callback();
});

// See elements.js's identical task for the full explanation (see Bug #76473 / #76468).
gulp.task("viewer-element:scripts:copy-worker", function () {
   const workerFiles = glob.sync(path.join(NG_VIEWER_ELEMENT_DIR, "worker-*.js"));

   if(workerFiles.length === 0) {
      return Promise.reject(new Error(
         `viewer-element:scripts:copy-worker found no worker-*.js in ${NG_VIEWER_ELEMENT_DIR} -- ` +
         "expected Angular's production build to emit HeartbeatWorkerService's worker chunk."));
   }

   return gulp.src(workerFiles)
      .pipe(gulp.dest(APP_DIR));
});

gulp.task("viewer-element:scripts:concat", function () {
   return gulp.src(scriptFiles)
      .pipe(requireNonEmptyStream("viewer-element:scripts"))
      .pipe(wrapInIIFE())
      .pipe(concat("viewer-element.js"))
      .pipe(gulp.dest(APP_DIR));
});

// Fail the build if the concatenated bundle no longer parses as a classic script, or if
// import.meta was replaced by esbuild's empty-object stub instead of the real script URL.
gulp.task("viewer-element:scripts:verify", function (callback) {
   verifyClassicScriptBundle(path.join(APP_DIR, "viewer-element.js"));
   callback();
});

gulp.task("viewer-element:scripts", gulp.series([
   "viewer-element:scripts:bundle-main",
   "viewer-element:scripts:copy-worker",
   "viewer-element:scripts:concat",
   "viewer-element:scripts:verify"
]));

gulp.task("viewer-element:concat-css", function () {
   return gulp.src(cssFiles)
      .pipe(concat("_concat-viewer-element.scss"))
      .pipe(replace(/(@font-face[^}]*})/g, "@at-root{$1}"))
      .pipe(gulp.dest("target/generated-resources/gulp/inetsoft/web/resources/viewer-element/"));
});

gulp.task("viewer-element:sass", function () {
   return gulp.src("projects/portal/src/viewer-element.scss")
      .pipe(sass())
      .pipe(replace("inetsoft-viewer :root", "inetsoft-viewer"))
      .pipe(replace("inetsoft-viewer body", "inetsoft-viewer"))
      .pipe(replace("#inetsoft-viewer-overlay :root", "#inetsoft-viewer-overlay"))
      .pipe(replace("#inetsoft-viewer-overlay body", "#inetsoft-viewer-overlay"))
      .pipe(postcss([cssnano()]))
      .pipe(gulp.dest("target/generated-resources/gulp/inetsoft/web/resources/app/"));
});

gulp.task("viewer-element:css", gulp.series(["viewer-element:concat-css", "viewer-element:sass"]));