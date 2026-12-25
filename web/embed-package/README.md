# StyleBI Embed Elements

Prebuilt StyleBI web components for embedding charts, tables, crosstabs, gauges, text, images, and viewers in other web
applications.

## Install

Add a project-level `.npmrc` entry for the GitHub Packages scope:

```text
@inetsoft-technology:registry=https://npm.pkg.github.com
```

Install the package:

```bash
npm install @inetsoft-technology/stylebi-embed-elements
```

## Use

Register the chart, table, crosstab, gauge, text, and image elements:

```ts
import { registerElements } from "@inetsoft-technology/stylebi-embed-elements";

await registerElements();
```

Register the viewer element:

```ts
import { registerViewer } from "@inetsoft-technology/stylebi-embed-elements";

await registerViewer();
```

Register everything:

```ts
import { registerAll } from "@inetsoft-technology/stylebi-embed-elements";

await registerAll();
```

The package publishes these custom elements:

- `inetsoft-chart`
- `inetsoft-table`
- `inetsoft-crosstab`
- `inetsoft-gauge`
- `inetsoft-text`
- `inetsoft-image`
- `inetsoft-viewer`

## Theme

Each of the seven elements takes a `theme` attribute that lets the host page choose a light or
dark look:

```html
<inetsoft-table url="..." theme="dark"></inetsoft-table>
<inetsoft-viewer url="..." theme="light"></inetsoft-viewer>
```

- The values are `light` and `dark`, compared ignoring case (`Dark` and `LIGHT` apply).
- The value wins over the dashboard's own setting, for that element only. It is applied to the
  element's own running copy of the dashboard and is never saved to the stored dashboard. Export,
  email, and scheduled runs of the stored dashboard are not affected.
- Without the attribute nothing changes: the element follows the dashboard. A dashboard whose
  theme is "Follow portal" is stored with the light look, so an element embedded without `theme`
  shows it light, whatever the portal's own light or dark setting is. Use `theme="dark"` to get
  the dark look.
- Any other value (for example `auto` or `blue`) is ignored and the element follows the dashboard.
  The browser console shows
  `inetsoft element: theme="<value>" is not supported; use "light" or "dark". Following the dashboard.`
- Only objects that already have a modern look change. A dashboard with no modern look is left
  as it is, and the console shows
  `inetsoft element: theme ignored; the dashboard has no modern look; modernize it to use theme.`
  With `theme="dark"` the element may show the dark surface for a moment (about a quarter of a
  second) before the dashboard answers, then returns to the dashboard's own look.
  Once the theme is ignored, the element sets a `theme-ignored` attribute on itself. It is internal
  (the dark surface rule reads it); do not set it by hand.
- An element attached to an already open runtime (a url with a runtime id) ignores `theme`, and
  the console shows
  `inetsoft element: theme ignored; theme is ignored for an element attached to an open runtime.`
- Changing the attribute on a live element opens the dashboard again with the new value.
- `inetsoft-viewer` writes no class to the host page's `<body>`: its look follows the attribute
  on the `<inetsoft-viewer>` element itself and on its popup layer.

## Package Contents

- `elements.js` and `elements.css`
- `viewer-element.js` and `viewer-element.css`
- `worker-*.js`, a background worker that `elements.js` and `viewer-element.js` load from
  their own directory
- `assets/` for fonts, icons, and viewer images

`elements.js` and `viewer-element.js` can also be loaded directly, either with a classic
`<script src="...">` tag or with `<script type="module" src="...">`.

## Publish From This Repository

Build the package locally:

```bash
npm run package:embed
```

Publish to GitHub Packages:

```bash
NODE_AUTH_TOKEN=<github_token> npm run publish:embed
```
