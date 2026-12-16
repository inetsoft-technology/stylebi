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

const NG_ELEMENTS_DIR = "target/generated-resources/ng/inetsoft/web/resources/elements";
const REBUNDLE_DIR = "target/generated-resources/gulp/tmp/elements";
const APP_DIR = "target/generated-resources/gulp/inetsoft/web/resources/app";

// The esbuild @angular/build:application builder hashes output filenames as "<name>-<HASH>.js".
// main-*.js is taken from REBUNDLE_DIR, not from the ng output: it is the esbuild re-bundled
// copy (see elements:scripts:bundle-main), in which every chunk-*.js it imports is inlined
// rather than left as a dangling cross-file `import`.
const scriptFiles = [
   `${NG_ELEMENTS_DIR}/polyfills-*.js`,
   `${NG_ELEMENTS_DIR}/scripts-*.js`,
   `${REBUNDLE_DIR}/main-*.js`
];

const cssFiles = [
   "target/generated-resources/gulp/inetsoft/web/resources/app/global.css",
   `${NG_ELEMENTS_DIR}/styles-*.css`
];

// Wrap each file's content in an IIFE to prevent variable name collisions.
// Use .call(window) so that UMD libraries (e.g. tern) that rely on `this`
// pointing to the global object still work in strict-mode Angular bundles, and so that `this`
// is the same whether elements.js is loaded as a classic script or as a module.
const wrapInIIFE = function() {
   return through.obj(function(file, encoding, callback) {
      if(file.isBuffer()) {
         const content = file.contents.toString(encoding);
         file.contents = Buffer.from(`(function(){\n${content}\n}).call(window);\n`, encoding);
      }
      callback(null, file);
   });
};

// Angular's built main-*.js contains a literal import.meta.url reference (HeartbeatWorkerService's
// Worker construction, reached via StompClientService). elements.js is loaded both as a classic
// <script src="..."> by embedding pages and as <script type="module"> by the embed package's
// loader.mjs, and import.meta is a parse-time SyntaxError in the former. Re-bundling main-*.js
// with esbuild --format=iife inlines its chunk-*.js imports and removes the literal import.meta;
// the banner/define pair in esbuild-classic-script-rebundle.js substitutes the bundle's own
// script URL for it, rather than esbuild's silent empty-object stub (which would make the
// Worker construction throw a caught TypeError and silently fall back to setInterval).
gulp.task("elements:scripts:bundle-main", function (callback) {
   rebundleMainForClassicScript(NG_ELEMENTS_DIR, REBUNDLE_DIR);
   callback();
});

// worker-*.js (Angular's own build output) must be a sibling of the concatenated elements.js
// at serve time, since the re-bundled main-*.js resolves the Worker's URL relative to
// elements.js's own script URL. Angular writes it under .../resources/elements/, which is a
// separate Maven <resource> root from .../resources/app/ and is excluded from the packaged jar
// (see web/pom.xml), so copy it next to elements.js (see Bug #76473 / #76468).
gulp.task("elements:scripts:copy-worker", function () {
   const workerFiles = glob.sync(path.join(NG_ELEMENTS_DIR, "worker-*.js"));

   if(workerFiles.length === 0) {
      return Promise.reject(new Error(
         `elements:scripts:copy-worker found no worker-*.js in ${NG_ELEMENTS_DIR} -- ` +
         "expected Angular's production build to emit HeartbeatWorkerService's worker chunk."));
   }

   return gulp.src(workerFiles)
      .pipe(gulp.dest(APP_DIR));
});

gulp.task("elements:scripts:concat", function () {
   return gulp.src(scriptFiles)
      .pipe(requireNonEmptyStream("elements:scripts"))
      .pipe(wrapInIIFE())
      .pipe(concat("elements.js"))
      .pipe(gulp.dest(APP_DIR));
});

// Fail the build if the concatenated bundle no longer parses as a classic script, or if
// import.meta was replaced by esbuild's empty-object stub instead of the real script URL.
gulp.task("elements:scripts:verify", function (callback) {
   verifyClassicScriptBundle(path.join(APP_DIR, "elements.js"));
   callback();
});

gulp.task("elements:scripts", gulp.series([
   "elements:scripts:bundle-main",
   "elements:scripts:copy-worker",
   "elements:scripts:concat",
   "elements:scripts:verify"
]));

gulp.task("elements:concat-css", function () {
   return gulp.src(cssFiles)
      .pipe(concat("_concat-elements.scss"))
      .pipe(replace(/(@font-face[^}]*})/g, "@at-root{$1}"))
      .pipe(gulp.dest("target/generated-resources/gulp/inetsoft/web/resources/elements/"));
});

// elements.scss scopes the shared/global CSS under all 6 custom element tags (they're all
// registered from the same bundle - see main-elements.ts). Sass compiles the nested `:root`/
// `body` selectors from the imported global stylesheet into a descendant combinator per tag
// (e.g. "inetsoft-table :root"), which never matches anything since no such descendant exists
// inside a custom element - so each tag needs its own replace down to a plain ancestor selector.
const ELEMENT_TAGS = [
   "inetsoft-chart", "inetsoft-crosstab", "inetsoft-table",
   "inetsoft-gauge", "inetsoft-text", "inetsoft-image"
];

gulp.task("elements:sass", function () {
   let stream = gulp.src("projects/portal/src/elements.scss")
      .pipe(sass());

   for(const tag of ELEMENT_TAGS) {
      stream = stream
         .pipe(replace(`${tag} :root`, tag))
         .pipe(replace(`${tag} body`, tag));
   }

   return stream
      .pipe(postcss([cssnano()]))
      .pipe(gulp.dest("target/generated-resources/gulp/inetsoft/web/resources/app/"));
});

gulp.task("elements:css", gulp.series(["elements:concat-css", "elements:sass"]));
