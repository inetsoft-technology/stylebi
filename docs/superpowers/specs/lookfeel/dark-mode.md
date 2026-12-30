# Dark Mode

Current design, decisions and open work for dark mode in the portal and in designed dashboards.
Written 2026-11-06 from a code audit. Enterprise Manager (EM) has its own theme mechanism
(`emDark`, `theme-dark.css`) and is **out of scope** here.

This is the single place dark-mode decisions are recorded. See "Relationship to older docs" and
"Basis and limits" at the end before relying on the older Phase 9B plan or the roadmap.

## The model in three sentences

1. **Dashboards are dark because they were stamped dark.** Each assembly carries a mark
   (`MODERN_LIGHT` or `MODERN_DARK`), and rendering and export read that mark.
2. **The portal shell follows the viewer's preference** (user, then org, then site, unless an
   admin locks it). It does not depend on any dashboard's stamp.
3. **A viewer's preference never recolors dashboard content.** A dashboard is always drawn in the
   mode it was designed for, and has to look right inside either shell.

## Two surfaces

| | Shell (portal converted; composer converted, phase 2 failures open: see Status) | Designed dashboards |
|---|---|---|
| What it is | Navigation, panels, dialogs, lists, forms | Charts, tables, KPIs, selection, calendar, titles |
| Selected by | A `shell-dark` class on `<html>`, written by the server | The assembly's `VizMark` |
| Controlled at | Org and site, in EM Look and Feel (PR22); a user preference in Preferences (PR21); an admin lock | Author, per dashboard (switch-mark, Modernize, Revert) |
| Org/site setting | `portal.shellDark` (EM "Default Appearance", default light) and `portal.shellDark.locked` (EM "Allow users to choose", default allowed) | `viewsheet.darkMode` (EM "Dark Mode for New Dashboards") decides what **new** assemblies are stamped with, and also puts `viz-shell-dark` on the portal's, composer's and viewer's `<body>`, whose hover, selection and outline tokens reach unmarked dashboards too (see "Key facts") |

## How it works today (dashboards)

Code to read first:

- `core/.../uql/viewsheet/internal/VizMark.java`: the persisted mark (XML attribute `vizMark`).
- `core/.../uql/viewsheet/internal/VizContext.java`: `VizContext.of(assemblyInfo)` turns a mark into
  `modern`, `dark` and `density`. Dark never applies without modern.
- `core/.../uql/viewsheet/internal/VS*Defaults.java`: the resolvers (table structure, chart chrome,
  title chrome, output chrome, palette, calendar).
- `core/.../web/composer/vs/controller/ModernizeViewsheetService.java`: `switchMark`, Modernize, Revert.

Key facts:

- **The org setting is a creation-time switch.** `viewsheet.darkMode` (org-scoped, falling back to
  the site value; EM labels it "Dark Mode for New Dashboards" since PR22) chooses the stamp for new
  assemblies, and also sets the body class below. Turning it off or on does not change an existing
  dashboard's stamp. The only route back is the per-dashboard Revert.
- **Most dark values are seeded, not computed.** `seedChromeDefaults` writes DEFAULT-tier values
  into the assembly's own formats and chart descriptor: borders, card background, gridlines, title
  ink, padding, density sizes, palette. This is deliberate, so the values travel in an exported
  asset. It runs at creation, on Modernize, Revert and switch-mark, and on every state or bookmark
  restore (`reseedAfterRestore`).
- **Some values are resolved at render time:** the model flags (`VSObjectModel` `vizDark`),
  `GraphGenerator`, table density and structure.
- **Teal and Amber draw a second stop table on a dark chart** (Feature #85036), dim for the lowest
  value and bright for the highest, for a seeded and for an author-picked ramp. The table is chosen
  when the chart is drawn (`DivergingRamps.drawsDarkRamp`, applied to the render clone of the colour
  frame) and is never stored, so a saved dashboard, a mark switch and a light export follow. A chart
  that paints its own light surface under the marks keeps the light stops, and so does a map on web
  map tiles, whose brightness is not known (on a dark Mapbox style its highest value stays faint).
  Contours keep their own rule (`darkDirection`, #83363). The editor's swatches follow `ChartBindingModel.darkRamp`.
  Variance has no dark table: its lightness is flat and tuned for both surfaces.
- **Tiers protect author choices.** A USER or CSS-tier color outranks the seeded DEFAULT tier, so
  author-set formats survive a mark switch.
- **Browser styling follows the assembly**, not the org: `viz-modern` and `viz-dark` classes sit on
  each assembly wrapper, and tooltips carry their own `widget__tooltip--dark` class. Tokens are in
  `web/projects/portal/src/scss/_viz-tokens.scss`.
- **One read still follows the org gate:** the shell body classes (`viz-shell`, `viz-shell-dark`;
  `portal/app.component.ts:280`, `composer/app.component.ts:153`, `vsobjects/viewer-app.component.ts:3371`,
  with Modern Visualization on). `viz-shell-dark`'s tokens (`_viz-tokens.scss:212-214`, `:221-239`)
  change hover, selection and outline body-wide, unmarked dashboards included (record correction,
  PR22, owner r1 C1: this doc said the setting decides only the stamp).
  Chart tooltip style, tooltip look and inline SVG follow the chart's mark (Bug #82254).

## Exports

Decision: **exports follow the stamp.**

- PDF, PPT and PNG paint a page background, so a dark-marked dashboard exports dark and a
  light-marked one exports light.
- Excel cannot paint a background, so it substitutes the legacy near-black ink
  (`AbstractVSExporter.paintsPageBackground()` and `applyDarkOptOutInPlace`).
- Print layouts and legacy reports skip the dark substitution (`VsToReportConverter`).
- A print layout does not paint the default dark page, so a dark chart exported as designed stands on
  white paper. Its light text is faint there, and since #85036 so are the highest values of a Teal or
  Amber ramp. Print and the Composer's print layout preview draw dark content light since #85586; for
  an exported file, choose the light PDF. A page colour the author set is painted.
- Scheduled and emailed output uses the same exporters (`ViewsheetAction` has no mark or gate reads
  of its own), so it follows the stamp too.
- This keeps the guarantee the resolvers are built on: live view and every export resolve the same
  default. The original Phase 9B recommendation (exports always light) was not adopted.

### Per-export "light" option (#85033)

Dark print output is uncomfortable, so a PDF export has a choice of **as designed** (default, follows
the stamp) or **light**. It is offered in the PDF export dialog, the viewer's Email dialog and the
scheduler's email action. The viewer's Print and the Composer's print layout preview have no choice:
they are always light when there is dark content (#85586). The scheduler's Save to Disk stays as
designed, and every other format ignores the choice (`VSExporter.setLightExport`,
`supportsLightExport()`).

How it works:

- The exporter draws a clone with the light look (`VizModernizeUtil.applyLightForExport`) from a private
  view of the sandbox (`ViewsheetSandbox.createExportView`), on the canvas and through a print layout.
  The view shares the data, the variables, the form edits and the lock. Its viewsheet, its script scope
  and everything drawn are its own. The viewer's sheet, sandbox and caches are not touched.
- Only `MODERN_DARK` infos change, each judged by its own mark, in embedded viewsheets at any depth
  and in the texts of a print layout's header and footer. Unmarked and light content is untouched.
- Only default colours are written (`VSAssemblyInfo.reseedColors`). Sizes, paddings, positions, legend
  place, the stored ramps, dimension colours and author-set (USER or CSS tier) colours stay, so the
  option does not promise an all-white page. The stops a Teal or Amber draws follow the mark, so the
  copy draws the light ones.
- `VizModernizeUtil.hasDarkContent` decides whether the export and Email dialogs offer the choice, and
  whether Print and the print layout preview are light (`ExportControllerService.isLightExport`, from
  `previewPrintLayout`, after the refresh). `VSExportService` has no such rule, as none of its callers
  sets `previewPrintLayout`.

What a change to seeding or export must keep:

1. `applyMark` is not a substitute. It also marks legacy content, skips embedded content, moves density
   sizes and bottom-tab children, and drops dimension colours.
2. A colour seed added to `ChartVSAssemblyInfo.seedChromeDefaults` or `seedTypeDefaults` also belongs in
   its `seedColors`. Other types run their whole seed. `VizLightExportTest` compares every info type
   with one created light.
3. A view run copies default colours out of `FormatInfo`: into the values of a selection, the items of a
   checkbox or radio button, and, through `FormatInfo.getFormat(path, false)`, into the formats of the
   other parts. `reseedColors` moves those copies too.
4. The clone of a chart shares its runtime axes, and the runtime fields of candle, Gantt and relation
   charts, with the live chart. They are copied before anything is written.
5. The light copy must stay out of the runtime viewsheet and its sandbox. Their cached graphs and view
   tables do not record the mark, a refresh replaces their sheet, and whatever a user saves, bookmarks or
   edits meanwhile is taken from them. State that only a sandbox field holds must also be copied in the
   export view's constructor.
6. Exports and emails of one runtime viewsheet take its export lock (`RuntimeViewsheet.getExportLock`),
   before its monitor and before a sandbox lock. Exports as designed replace its sheet by a copy while
   they hold it. Code that holds a sandbox lock must never wait for it.
7. Running a chart's script gives each field a runtime axis made from the axis as drawn, and no render
   writes its default label colour again. `applyLightForExport` moves it.

The viewer's Print button is a server PDF export
(`/export/viewsheet/<id>?match=true&current=true&previewPrintLayout=true`), which the server draws
light when the dashboard has dark content (#85586), without a print layout too. As designed is
available from the export dialog. `lightExport=false` does not turn it off. The portal styles contain
no `@media print` rules: browser printing of a dark shell drops the backgrounds and darkens light text
by default (Chrome), which stays readable.

## Shell dark (portal and composer converted; released in PR22: EM Look and Feel and Preferences)

**Implementation phases, not release phases:** phase 1 is the portal, phase 2 is the composer. Both
are complete; PR22 exposes the setting and its lock in EM and offers the Preferences row to every
named user, and #85038 to the guest with security off (see Rollout). Defaults are unchanged: light,
and users may choose. Gate M and the before-release check are done (see Status).

`viz-shell-dark` on `<body>` switches viz tokens only (org "Dark Mode for New Dashboards"). Shell dark is
separate: it darkens the shell chrome, the portal's and the composer's, and leaves dashboards to
their own mark.

How it works (Feature #80673):

- **A `shell-dark` class on `<html>`,** independent of Modern Visualization and of `viz-shell-dark`.
  The app's rules live in `web/projects/portal/src/scss/_shell-dark.scss`, scoped under
  `:root.shell-dark` or `:where(.shell-dark)`, and component styles read dark-only roles (below). The
  login page (which loads `global.css` but no component styles) and the workspace chooser (which
  loads neither) are server pages, so `login.css` and `layout.css` carry their own dark rules, scoped
  the same way. The dark rules apply only under the class. Ten both-shell changes shipped with this
  work and are not gated by it: the New Data Source cards (#8277), the hover consistency pass (one
  hover language, see shell-design-spec.md), the composer's selection indicators (PR8: handles,
  the selection and layout outlines and the authoring marquee use one content-independent two-tone
  design, a #123C44 stroke with a white halo, the same in both shells; custom-theme pages keep their
  earlier look, apart from two layout-pane differences: a transparent outline where there was none,
  and 8px corner handles where the AI assistant's stray CSS had shrunk and moved them), the
  composer's drop feedback (PR9: the same two-tone pair; a drop target on the canvas gets a solid
  stroke with a 4px halo, a faint white wash and no resize handles, so drop differs from selection by
  form; the selection container's insertion bars carry a terminal dot; the line-end snap ring, the
  freehand table's cell grid, the chart drop region and the binding editor's field drop border are
  two-tone too; the binding editor's chart drop region also applies when that editor is opened from
  the viewer's Edit mode, since it is the same component, while the wizard preview's stays green;
  custom-theme pages keep their earlier drop look, with no exception), the composer's resize and
  move feedback (PR10: the same pair; the resize value labels of the chart, the tables, the
  selection list and tree, the check box and radio button and the titles are a #123C44 fill with
  white text and a 1px white ring, and the resize lines and preview frames (the legend move outline,
  the selection list's cell, measure-bar and column-width frames) are a #123C44 stroke with a 1px
  white halo (drawn inside the border on the measure bar, which fills its clipping cell), on the
  composer canvas and in the binding editor, including the binding editor opened from the viewer;
  the viewer and the wizard preview keep their grey, and custom-theme pages keep their earlier look,
  with no exception, assuming no theme has its own `.bd-primary` rule, which the selection list's
  cell-resize border now overrides), the composer's authoring overlays (PR11: they follow the
  dashboard's background rather than the shell; on a dark background each overlay mirrors its
  light-dashboard look in the dark surface family. The items drawn over an object (the Edit button,
  the empty chart's card, button and drop zones, and the script, condition and lock badges, except on a
  shape) follow it on modern objects only; the line's icons, the snap grid, the page break's
  label and the intro card follow it on any dashboard, classic ones included. So does the in-place
  text editor (PR12), on any dashboard: on a dark background, a Text with no fill and light text
  edits on the dark surface instead of white; dark text, a Text with no colour of its own and an
  author's fill keep today's box. The binding editor follows the object's own mark instead. The
  viewer, the wizard preview and custom-theme pages keep today's look), and the composer's snap
  guides (PR12: the lines drawn while an object is dragged in the dashboard, print and device
  panes take one palette colour, readable on light and dark dashboards; the colour is a single
  token, `--inet-composer-snap-guide`, so it can be changed; the same in both shells, 2px, with no
  ring; custom-theme pages keep the old colour), the worksheet editor's endpoint discs (PR17,
  approved by the owner on 2026-12-14: the join and concatenation discs and the union, intersect and
  minus icons return to teal on their own role, `--inet-graph-endpoint-color`, `#105E5A` in light, as
  main and the classic look draw them, and `#4FB3BC` in dark, where the glyph on a teal or hovered
  disc is dark; the portal's Data pages draw the same discs; hover stays orange, invalid and indeterminate
  discs stay red), the control edges and the Zoom menus' check (PR19b, approved by the owner on
  2026-12-16: see "Control edges" below), and the dark mark's ink on a dark-marked dashboard's state
  chips and states popover (PR19a, approved by the owner on 2026-12-17: see "PR19a's fixes" below);
  everything else in a light shell is unchanged.
- **Resolved on the server** by `ShellDarkMode.resolve()`, called from `HomePageController` and the
  Preferences POST: a custom theme or Custom CSS is never dark (Custom CSS is looked up only when the
  rest gives dark, see "Custom CSS keeps the shell light" below); then the admin lock,
  `portal.shellDark.locked` (org scoped with the site value as fallback, default false), which gives
  everyone the org default (below) and ignores a stored choice but keeps it for when the lock is
  lifted; then the user's
  choice (`light` / `dark`), a named user's from `UserEnv` `shellAppearance`, the guest's from the
  browser (see "The guest" below); then `portal.shellDark`, org scoped with the site
  value as fallback, default false. The user chooses in Preferences, Appearance (PR21): Default
  (Dark) or Default (Light), naming the org default, then Light and Dark; Default removes the stored
  choice. Under the lock the row shows the enforced mode, disabled, with "Set by your administrator
  for everyone."; on a custom theme or with Custom CSS it is hidden. It is offered to a
  named user, and to the guest with security off, on a portal with no custom theme and no Custom CSS
  (`ShellDarkMode.isAppearanceOffered`;
  PR22 removed PR21's rollout gate, which offered it only where the org default was dark or the user
  already had a choice stored). The dialog sends a choice only when the user changed it, and
  the server takes a missing value as no change, so no client drops a stored choice. OK reloads the
  portal when the resolved mode changes, and only then: the class is rendered into each page and
  framed viewer.
- **The guest** (#85038): with security on (`SecurityEngine.isSecurityEnabled()`, read through
  `SUtil.isSecuredGuest`) the guest has no Preferences: no menu item, the endpoint refuses, and the
  `openDialog=preferences` parameter and page message do nothing. The guest gets the default. With
  security off every visitor who doesn't sign in is the guest, so the choice is the browser's
  (`ShellDarkMode.isBrowserChoice`): Preferences, OK writes the `inetsoft.shellDark` cookie, never
  `UserEnv`, and Default expires it. A `shellAppearance` value in the guests' shared file decides
  nothing. A page load keeps a valid choice, also under the lock, a custom theme or Custom CSS,
  because it is stored nowhere else; a save under any of them writes nothing. With security off the
  cookie is the guest's whoever is signed in: a named user (the built-in `admin` can sign in) neither
  writes nor expires a valid one, by a page load or by Preferences, OK. Their own choice stays in
  `UserEnv` and
  decides their own pages, and the login page follows the guest's choice. The dialog has no Email
  field for the guest. The history bar setting stays shared, in `UserEnv`.
  A Follow portal dashboard is opened over the WebSocket, with a user but no request, so the
  handshake (`RequestAttributeHandshakeInterceptor`) and Preferences, OK copy the choice to an
  attribute of the browser's own HTTP session, where `ShellDarkMode.resolve(Principal, boolean)`
  reads it. Known limits: a dashboard opened later in a tab that was open before the choice changed
  shows the new choice inside the old page, as for a named user; and in a cross-site frame whose
  session cookie is `SameSite=None` the choice cookie is not sent, so the frame shows the default,
  and its handshake removes the session's copy until the top-level tab connects again.
- **The EM control** (PR22): Look and Feel, under "Portal and Composer", below "Dark Mode for New
  Dashboards". "Allow users to choose" writes `portal.shellDark.locked` inverted (a checkbox at site
  scope; at org scope "Site setting (Allowed|Not allowed)", "Allowed", "Not allowed"). "Default
  Appearance" ("Appearance" when users may not choose) writes `portal.shellDark` ("Light", "Dark";
  at org scope first "Site setting (Light|Dark)"). "Site setting" removes the org's own key
  (`LookAndFeelService.java:221-227`, `:243-267`); an org Reset removes both org keys and a global
  Reset removes the two site values, so the defaults (light, users may choose;
  `defaults.properties:151-152`) apply (`LookAndFeelService.java:407-416`); neither Reset touches
  `viewsheet.darkMode`.
  Lock precedence (E6): both keys are read org first, then site (`ShellDarkMode.resolve` through
  `isScopedTrue`; `isOrgTrue`), so an
  organization's own value of either key wins over the site's: its own "Allowed" overrides a site
  lock, and its own Default Appearance is what its users see, even under a site lock. A site lock
  binds the orgs that follow the site setting. On a multi-tenant site the EM's site-scope hint under
  the lock says so: "Everyone sees Dark, unless an organization has its own setting." (and the Light
  twin); a single-tenant site keeps "Everyone sees Dark." EM itself is not themed by it.
- **Before first paint:** one server-rendered index serves the portal, viewer, composer, wizard and
  embed routes, and the class is in that HTML, so a dark user never sees a light frame. Embed routes
  (`/app/embed/**`) are the exception: they are shown inside a customer's own page, which shell dark
  must not restyle, so they always render light, as does the login page shown for one, and they
  leave the cookie alone. The login
  page and the workspace chooser (`/`) use the `inetsoft.shellDark` cookie, which remembers only the
  user's own choice (`dark` or `light`, HttpOnly, one year), written only when the preference
  decided. Otherwise they read the organization default live, for the organization the host or path
  names (the default organization on a single-tenant server), else the site default, so turning the
  setting off takes effect at once. On a multi-tenant host that names no organization, the dark
  decision reads the site key, and the theme check the default organization for a visitor who isn't
  signed in (on `/`, a signed-in user's own). Old `1` and `0` values are ignored, and expired or
  replaced at the next portal load. The Preferences Appearance row writes the preference (PR21), and
  its OK sets or expires the cookie as a portal load would. A locked mode is never remembered: under
  the lock the portal expires the cookie, and the login page and `/` read the lock before the cookie.
  All of this is with security on. With security off the cookie is the guest's choice itself, and no
  page or named user changes a valid one (see "The guest").
  The signup, signup detail, restricted and error pages follow the shell. A named user resolves
  like the portal. An unknown user or the guest resolves like the login page, but only on a
  top-level navigation the browser declares (`Sec-Fetch-Dest: document`). A custom theme, an embed
  (including a forward from one) and a framed request render light. These pages never write the
  cookie.
  Custom CSS keeps all of these pages light too, although they don't link it. It is read for the
  organization whose default the page uses, so a host that names no organization reads the site value;
  the guest's pages also check the guest's own organization.
- **Dark neutrals:** one block overriding the shell tokens and the Bootstrap values the bridge does
  not cover, from `visualization-palette-swatches.html`: canvas `#1C1B1F`, surface `#252428`, subtle
  `#2D2B30`, border `#49454F`. Component literals take dark-only roles,
  `var(--inet-dark-<role>, <light literal>)`, which only the dark block defines. The values are
  final (D4, PR7).
- **Dashboard content keeps the light look:** inside the canvas (`$dashboard-content`; the boundary
  variables `$dashboard-content`, `$content-popup` and `$outside-content` are in `_variables.scss`,
  because light-and-dark shell rules use them too) the light tokens are restored and the dark-only
  roles reset, so content computes exactly as in a light shell. The same applies to a dashboard
  control's own popups attached to body (the combo box value list over 500 labels, the combo box /
  text input / table cell date calendar), except a dark-marked assembly's calendar, and its combo box
  value list when the format background does not cover the list (unset, or alpha below 100%): those
  follow the assembly's mark and take the dark surface (Bug #82946). An opaque format fill keeps the
  list light, hover and selected included. App command menus (context menus, the mini-toolbar More
  menu) and tooltips are shell chrome; annotation tooltips are the exception and keep the
  annotation's own fill (white by default), as in a light shell.
- **Clickable cards** (home cards, workspace chooser tiles, New Data Source cards) hover the same as
  in the light shell's "Clickable cards" rule (shell-design-spec.md): primary border plus the dark
  medium shadow, no lift and **no hover ring** in either shell. Hover, focus and selected are three
  distinct states, and a light hover with the ring was pixel-identical to focus. Focus keeps the
  `2px` ring at the dark strength (`.75`); the New Data Source cards are not keyboard-focusable yet
  (Bug #81489).
- **Dark states** (the shell's interaction states in a dark shell; Material 3 states, m3.material.io):
  - hover uses the shell's neutral fills (`#37353B`; selected `#45424B`); icon buttons show a neutral
    chip; a selected item keeps its selected fill on hover; states get lighter as they get stronger;
  - primary buttons keep the orange fill with the dark on-primary text (`#1C1B1F`, 5.5:1); hover and
    focus lighten the fill to the dark link orange; a press lightens a step further
    (`brightness(1.12)`, where a light shell darkens to `.9`);
  - a disabled primary button uses on-surface at 12% for the container and 38% for the label, and a
    disabled checked checkbox, radio or switch uses on-surface at 38% with its mark, dot or knob in
    the surface color, both at full opacity (the light shell's faded orange turns brown on dark
    surfaces); forced colors keep the fade;
  - focus is the `2px` ring at `.75` (`--inet-focus-ring-color`) for all shell focus, the home
    cards and workspace chooser tiles included;
  - tooltips and popovers are opaque raised surfaces; danger text uses its own dark role (the danger
    color is kept for borders and fills).
- **Control edges** (PR19b, both shells): at rest, a field and a button attached to a field show an edge
  of at least 3:1 (WCAG 1.4.11), apart from the exceptions listed below. The color is
  `--inet-shell-border-control`: `#888379` light (3.77 on `#FFFFFF`, 3.28 on `#F1EFEA`) and `#7E7984`
  dark (3.64 on `#252428`, 3.30 on `#2D2B30`). Dividers, panes and cards keep the divider tone.
  Dashboard content, themed pages, light classic, the embeds and the composer's print and device
  layouts keep their earlier edges; dark classic follows the dark shell.
  - **What moves:** inputs, selects, color triggers and their add-ons, switch tracks, the calendar's
    month and year select, the Calculation inputs, the Select Worksheet trigger, the worksheet column
    header's rename input, the Text layout spacing input, the shelf-tile swatch rings and the framed
    palette's swatch hairline. In light, the CKEditor editing area takes the edge too. Its toolbar
    frame and other lines take the divider `#D9D5CC` (1.46), accepted: the editor's lines take the
    palette divider; the area carries the 3:1 edge.
  - **What doesn't, though under 3:1** (ratios computed from the tokens): the f(x) value-type toggle, the
    shelf tiles and their icon buttons, the Text row's layout designer button, the presenter "..."
    button, the shape, line, texture and size pickers' buttons, the color pane's scope, assign and icon
    buttons, the chart toolbar's button group, the search list box (dark only) and the multi-select
    list (`generic-multi-select-list`, in the Variable dialog and on the parameter page). accepted:
    pre-existing at BASE and not changed by this PR; the full 1.4.11 audit is Redmine #84348.
  - **Private tokens,** declared only in `inet-shell-state-tokens` (`_variables.scss`), so a themed
    page never has them:
    - `--inet-control-edge-color`: the edge.
    - `--inet-control-edge-inner`: the divider, for the swatch inside a color trigger. The trigger
      takes the edge, so the swatch doesn't double it.
    - `--inet-control-edge-on-fill`: the muted text color, where the edge fails 3:1 on a tinted fill:
      a selected table row, a hovered row (dark only), a swatch on a hovered shelf tile, the spacing
      input's chip and the worksheet column header (dark only).
  - **Where they are reset:** all three are set to `initial` in
    - `_variables.scss`: the light content rule, the light classic block, and the pins for the
      dark-marked calendar (light shell), the Table Style editor's sample table and the layout pane;
    - `_shell-dark.scss`: the dark content rule, and the dark-marked calendar's pin (dark shell);
    - `viewer-element.scss` and `elements.scss`: the embed hosts.

    The dark-marked combo box list has two pins of its own for `--inet-input-border-color` only; the
    content rule already resets its private tokens.

    Most fields read `--inet-input-border-color`, which the shell points at the control color. Each scope
    above also gives that token its earlier value, so a new scope needs both.
  - **Rule for a reader that moves:** it keeps its earlier selector and reads
    `var(--inet-control-edge-color, <its earlier expression>)` (or `-on-fill` or `-inner` in its place,
    with the same fallback). Where the token is off it draws exactly what it drew before, and its focus,
    open and invalid rules still win.
  - **Attached buttons:** only a secondary or default button attached to a field takes the edge, at
    rest, hover, press and focus. The field-group rule in `_bootstrap-override.scss` sets a private
    hook, `--inet-field-button-edge`, which only those two buttons' own rules read. Detached buttons
    (the Email browse "...", the border popup's Default, Cancel, the f(x) and sort buttons) keep the
    button edge by design.
  - **The attached buttons at `24b3633f97`:** 33 buttons in 27 groups, in 17 templates. The hook covers
    every shape:
    - the field and the button are both direct children of the group (22): `data-input-pane` (4),
      `viewsheet-options-pane` (2), `action-accordion` (4), `task-action-pane` (2),
      `task-options-pane` (4), `tabular-google-picker-editor`, `tabular-file-editor`, and the Copy
      buttons of `share-link-dialog` (:29 and :50, and :76 and :91 in the classic version);
    - the field is in a `.form-floating` wrapper (6): `data-auto-drill-dialog`,
      `logical-model-attribute-editor`, `query-fields-pane`, `vpm-conditions`, `datasources-xmla` (2);
    - the field is a `custom-select` (2): `calculate-pane`;
    - the button is in `.input-group-btn` (1): `presenter-property-dialog`;
    - the field is a `custom-select` or in a `.dropdown` wrapper, and the button is in
      `.input-group-btn` (1): `tabular-tags-editor`;
    - the field is a `tree-dropdown` (1, classic only): `format-presenter-pane`.
  - **Zoom menus** (composer, physical view, viewer): the current level shows a check (U+2713) in a
    `1.25rem` gutter reserved on every item, and carries `aria-current="true"`. It is an accessibility
    cue, so it also applies on themed pages and in classic.
  - **Accepted:**
    - Labelled default buttons and field-less button groups keep the divider tone: accepted: the label
      identifies the button. That includes the Apply split button; its
      collapse half is identified by its chevron.
    - The status-bar Layout switcher keeps the selected fill: accepted: the selected option is bold and
      announced as selected.
    - Dark attached button and number-stepper divider, hover and pressed: 2.90 against its fill;
      on a subtle surface's hover (the binding editor's Format tab) 2.60, light 2.97: accepted:
      transient states; the outer edge stays 3:1 or better (3.64 on a dialog, 3.30 on the subtle
      surface), and focus adds the ring.
    - PR19's rows, unchanged.
- **PR19a's fixes** (approved by the owner on 2026-12-17; the failures PR19 routed out):
  - **The wizard grid** (dark only): a VS wizard object that is not dark-marked (classic, or light-marked
    modern) is dashboard content. `$wizard-content-light` (`_shell-dark.scss:40`) joins the content
    restore (`:695`), the legacy viz-state rule (`:787`) and the rules whose dark value is not a token
    (`:792`), so the object renders as in the light shell; a dark-marked object keeps its dark look. It
    sits on a paper in the light shell's page colour, painted in the frame's padding box: `#F8F7F4`
    modern (`:860-863`), `#FFFFFF` classic (`:866-868`). The grid, the frame (`.object-border`), the
    handles, the mini-toolbar and "Click to Add" stay chrome and stay dark.
    - Classic titles were 1.70 (chart) and 1.56 (table, crosstab); now `#212529` on `#FFFFFF`, 15.43, as
      in light. Against the light shell, the interiors match at one step on classic rest 12/12 and hover
      and selected 21/24, and modern rest 11/12 and hover and selected 16/24; the other pairs differ by
      anti-aliasing, the dark tooltip's shadow and grid-line anti-aliasing. On the modern calendar the
      paper hides the grid dashes the light shell shows through the transparent body, by design.
      Outside the object boxes the chrome is unchanged, apart from 80 px where the calendar's month bar
      overflows its box by 1 CSS px (content).
    - The selected ring, unchanged chrome: "accepted: the selected ring's outer edge meets the grid at
      5.00-5.69, so the selected object is identified; its inner side meets the object's own edge or
      fill at 2.15-2.90 (classic: 2.15 on the `#DADADA` object border, 2.76 on `#F5F5F5`, 2.85 at the
      calendar top; modern: 2.61-2.90). The ring is unchanged chrome; the BASE-CSS render reads the
      same."
    - The wizard's paper is designed content inside chrome. PR19's judge (F3) flags it, and it is not
      counted (as the PR14 gauge tile and the PR16 preview card): 20 rows / 6 distinct.
  - **Classic content** (dark only): in a light shell a classic organization's content inherits main's
    palette from `body.viz-classic`, but the dark content restore re-declares the modern light tokens on
    every content root, so classic content drew the modern palette (88 base tokens differed). K
    (`_shell-dark.scss:878`, (0,4,1), after the restore's (0,4,0)) re-declares light classic's own
    values there: 125 declarations, tokens only, off on themed pages. Classic content now matches the
    light shell in the measured viewer and canvas frames (0 px at 1x and 2x), with two recorded residues:
    - the content restore's Bootstrap bridge sets `--bs-border-radius` to 3px, where light classic
      content keeps `.25rem` (`_variables.scss:1070-1074`, Bug #83155). K leaves it out on purpose:
      pinning it would override the shell radii on light-marked wizard objects in classic organizations;
    - a field-group default button and the Apply split button in content draw `#E0E0E0` in dark classic,
      where light classic draws `#105E5A` from a classic button rule gated off the dark shell
      (pre-existing, unchanged by K, out of scope).
    - Weight: the legacy viz-state rule (`:787`, (0,6,0)) declares the 15 `--inet-viz-*` state tokens on
      every content root with no viz scope, every classic one included, so K can't declare them; there
      they derive from K's bases. K-viz (`:1027`, (0,6,1), after `:787`) pins the five whose light-classic
      value differs from that derivation: `--inet-viz-selected-text` `#1F1F1B`,
      `--inet-viz-selected-border` and `--inet-viz-active-border` `#D97A1A`, `--inet-viz-warning-bg`
      `#F8E8CC`, `--inet-viz-anomaly-bg` `#F7DEDE`.
    - One rule that is not a token (the owner's decision, 2026-12-17): a content `.form-select`, and an
      input-group add-on that is not the group's direct child, take
      `var(--inet-control-edge-color, $input-border-color)` (`:848-854`, off on themed pages). Light
      content draws the literal divider there, `#D9D5CC`; with K's input token they would have moved to
      `#E0E0E0`. A direct-child add-on is left out, so the Apply split button's halves stay alike. Modern
      dark content and the light shell don't change.
    - The Table Style editor's sample table is not in K (`$content-preview-light` is not added): a
      classic organization's preview stays modern-light in the dark shell.
    - Known limit: inside a classic wizard object, item-level hover, selected and focus take the content
      restore's values, not light classic's; object-level rest, hover and selected match light within
      one step. Far better than BASE; not measured per item.
  - **A dark-marked dashboard's state chips and states popover** (both shells, by design: the mark
    decides): five rules in `mini-toolbar.component.scss`, gated `:host-context(.viz-dark)` (`:706`,
    `:807`, `:867-870`, `:875`, `:880`). The chip glyphs (the drill funnel, Date Comparison, an enlarged
    chart's exit chip), the leading marker's glyph, the popover's close glyph and its buttons ("Clear
    all") take the dark mark's ink, `--inet-viz-text-dark`: `#CAC4D0` on `#252428`, 9.05 (before 2.76;
    the marker 1.98, now 5.52 as painted; the close glyph 2.65-2.76). The popover's buttons get the
    mark's hover fill (10.24) and an inset 1px ring in `--inet-viz-active-border-dark` with the focus
    ring (4.23, 3.64 on the hover fill). The red warning chip keeps its colour. Light-marked dashboards
    don't change.
  - **The classic home tile** (dark only): the light-classic block is off in the dark shell, so the
    breadcrumb's home tile (composer, wizard, binding editor) fell back to `:root`'s transparent. Dark
    classic chrome (`_variables.scss:1096`) declares `--inet-navbar-home-bg-color:
    var(--inet-primary-color)` (`:1100`): `#ED711C` on `#141316`, 6.15, its white glyph 3.01, as in light
    classic. Modern organizations don't change.
  - **The classic dialog title size** (dark only, Bug #85048): main's `--inet-dialog-title-font-size:
    1.3125rem` is a size in the light-only block, so a dark-shell classic dialog title fell back to
    `:root`'s 14px. Dark classic chrome declares it too: 21px in both shells.
  - **The cue-parity check** (lost state cues): `shell-dark-classic-cues.spec.ts` checks that each token
    the light-classic block declares, whose `:root` fallback is transparent or initial, resolves to a
    fill in dark classic chrome, or is an allowed loss (four button tokens, Bug #82528). A post-pass over
    the sweep's inventories pairs each element across the two shells by id and flags a fill, border or
    underline cue that one shell draws and the other doesn't; an element found in only one shell is
    listed, not judged. The post-pass lives in PR19a's local sweep tooling (a copy of PR19's), not in
    this repository. On PR19a's after-measure the tile's 6 flags are gone, and there are 0 new flags on
    the re-captured surfaces.
- **Authored and third-party surfaces stay as designed for white:** CKEditor editing areas (email
  messages and annotations) and data source brand logos, which sit on a white circle in both shells.
  CodeMirror uses the Darcula theme in a dark shell, and the portal's Profile dialog asks the server
  for a dark profiling chart (`shellDark=true`).
- **Custom CSS keeps the shell light** (user ruling 2026-12-29, #85032; reverses the ruling of
  2026-11-20). A site with Custom CSS owns its whole look, so it is never offered dark. Any one of these
  counts, in community and Enterprise: `portal.customCss` is not blank; `portal.additional.styles` has a
  non-blank entry; the data space folder `web-assets/` has a `.css` file (any letter case) at any depth.
  JavaScript and `format.css` don't count, and what the CSS changes is not inspected. It is not a custom
  theme: `customTheme` stays false, so the light look doesn't change. `PortalCustomCss` holds the rule,
  and `HomePageController` links from it, so what is detected is what is linked. That includes a
  `web-assets` folder created after a server node has served its first portal, composer or viewer page:
  that node doesn't link it until a restart, so dark stays there until then, while deleting it takes
  effect at once.
  The check comes last, only when the mode would be dark (`Resolution.CUSTOM_CSS`), so a light page or
  dashboard open doesn't list the folder; only the Preferences offer always asks. So a user who chose
  light still resolves to that choice, and with security on the cookie keeps `light`, while a dark
  choice's cookie is expired as under a theme. If the check fails the shell is light, with a warning in
  the log. A stored choice is kept, and applies again when the Custom CSS is removed. A Follow portal
  dashboard opens light there; an always dark one stays dark. To get the built-in light and dark
  appearances, a site removes its Custom CSS.
- **A custom theme owns every colour** (user ruling 2026-12-21): with a custom theme, all colours are
  meant to flow from the theme and the dark shell doesn't apply. Done in Feature #85031: every #80673
  rule was audited, and those that gave a themed page a new hover, focus or selected colour are gated with
  `$not-themed` (`_variables.scss:374`), a zero-specificity suffix on the element. Component sheets write
  it out: the `:where(:root:not(.custom-theme))` prefix does not survive Angular's style scoping, and never
  matches in an embed. Themed pages keep main's icon-button (`.icon-btn-ghost`, `_themeable.scss:1017-1059`),
  tab (`_bootstrap-override.scss:1812-1823`) and dialog close (:667-694) hovers, among others. They still
  get the keyboard ring, the hovered card's border and shadow in the theme's primary colour, and the white
  circle behind data source logos. The modern dialog tabs (#84399, `_bootstrap-override.scss`) keep their
  underline style on a themed page, but the neutral hover fill is gated there: hovering an inactive tab
  changes only its text colour, also when the theme sets `--inet-ui-neutral-hover-bg-color` (#85060). The schedule
  task's condition type pills and its schedule and action list draw no strip, header, hover or selected fill
  there; the pills take the theme's text colour, and the selected one is marked by weight 600 and the
  selected-tab border colour (#85978). Some
  neutral hovers from other issues are not gated, for example the Format panel's Font popup (#84086).

Status: the portal (phase 1) is converted: token block, chrome and dialogs, `widget/`, third-party
widgets and the named symptoms (table header hover/sort, calendar day-of-week row, canvas, image
placeholder), plus one hover language across the shell. Verified with an axe contrast and
light-bleed sweep over the portal, content parity, and a pixel diff of the light shell against a
build without the feature; the results are summarized in the descriptions of #8420 and the hover
consistency PR.

The composer (phase 2) is converted, PR8-PR18, by module:

- canvas feedback, both shells: selection (PR8), drop (PR9), resize and move (PR10), authoring
  overlays that follow the dashboard (PR11), snap guides and the in-place text editor (PR12);
- binding and format colours (PR13), dark shell only;
- chart-type icons and gauge-face thumbnails (PR14, and #9565's selected chart-type card), dark only;
- the VS wizard's icons, "Click to Add" and object frame (PR15), dark only;
- the Table Style editor's preview, as content on a card (PR16), dark only;
- the worksheet editor (PR17): endpoint discs teal in both shells; dimmed nodes and the database
  query dialog in dark;
- shared widgets (PR18), dark only: the AI assistant panel, the Darcula script theme, the colour
  palette edge, the console icons and the colour scope toggle.

Phase 2: end-of-phase check run on `8e7cb7df81` (swept on `d03d73207e`, re-captured over
`8e7cb7df81`); 23 failures open (16 in PR19a, 7 owner-pending with the AI vendor), 524 rows at
1x and 2x. PR19a resolved its 16: it fixed the state chip funnel and popover close glyph (4 distinct,
86 rows) and the classic wizard chart title (1 distinct, 2 rows), accepted the drag ghost over a
dark-marked dashboard (2 distinct, 4 rows), and left the calendar month title (9 distinct, 392 rows)
owner-pending (see "PR19a's fixes" above and the list below). After PR19a, 18 are left, 436 rows (by
hand), and none is PR19a's: the calendar month title (owner-pending, Draft 1), the AI Assistant chat
body (7 distinct, 40 rows, with the vendor; the app's own panel frame and title strip are dark) and
the accepted drag ghost. PR19a's count re-ran PR19's sweep over the surfaces it changed, measured
before its rebase onto `ebed3d1230`, and merged the result over PR19's r7 data; the post-rebase gates
(lid, lid-expect-19a, the 14 changed specs) pass unchanged. PR19's judge reproduces 579 rows / 32 distinct on the r7
data alone and counts 499 / 34 after, which includes the wizard paper's 20 rows / 6 distinct, not
counted. PR19 fixed the classic viewer toolbar and the classic wizard mini-toolbar in the dark shell;
classic mini-toolbars in dashboard content keep their light look. The fixed surfaces were
re-captured at PR19's head. The error page card is closed in PR20: the error page takes the class,
and the card needs no rule (see the list below). PR22 releases the feature: EM Look and Feel and
Preferences, defaults unchanged (see Rollout).

- Parity: the viewer renders the same in both shells.
- Pass exceptions: disabled controls (placeholder text is not exempt), and values a merged PR accepted,
  listed in its body. A value under the line is written "accepted: <reason>".
- Record correction (PR22): decision 4, #81984's grey secondary text on a selected row at 3.91:1, was
  listed here as an accepted pass exception. It is fixed by #8920 (`0a9da429f7`): the row's secondary
  text takes the default text colour, 5.34:1 on `#4A4750`, over 4.5:1 (WCAG 1.4.3;
  `_shell-dark.scss:654-673`), so decision 4 is closed and no longer an exception. The PR7 decision
  record, `2026-11-20-shell-palette-pr7-decisions.md` (:31, :280, :322-325), carries the same stale
  #81984 claims; it is PR7's record and is not edited in PR22.
- Unmeasured (not a pass): the AI message styles; light Eclipse live (its static proof holds); 26 of
  the re-capture's targets still unreached, named in PR19's body; transient frames the sweep doesn't
  keep. For ordinary control edges and fills, the edge-and-fill check is dropped: a full 1.4.11 audit
  is separate accessibility work (Redmine #84348). Accepted values stay on the PR bodies' evidence.
  PR19a's unreached targets, by their sweep names: `ws-discs`, `layout-arrange-menu`, the combo lists
  (2), the date pickers (2), the value-type menus (2), `wiz-table-field-menu`, the
  `ai-assistant-icon` and enabled `redo-icon` glyphs, and the blank canvas strip frames.
- Fixed by PR19b (Shell-wide b; before is the old dark value, see "Control edges" above): the input
  borders and the borders of buttons attached to a field (1.65 on the dialog, now 3.64), the inline
  Calculation input borders (2.09, now 3.30), the shelf-tile swatch ring (1.65, now 3.64) and the
  three Zoom menus, where the selected fill was the only cue (1.70, now with a check).
- Record correction: PR13's dark shelf-tile hover border was accepted at 1.65, against a surface the
  tile doesn't sit on. The real value is 1.50 (`#49454F` on `#2D2B30`), accepted: decorative or
  mirroring light's weight (classic tile hover border). PR19b doesn't change it.
- Accepted by PR19a: the drag ghost over a dark-marked dashboard, "accepted: the drag ghost is a
  transient, pointer-following preview whose label meets 4.5:1 (4.61 over white); its edge identifies
  no control or state, and the drop target's outline carries the placement feedback".
- Closed in PR20, the error page card: the card edge `#454448` on `#1C1B1F` 1.77, "accepted: the card is a
  container, not a control; its edge identifies no control or state", and the card fill `#252428`
  on `#1C1B1F` 1.11, "accepted: the card is a container, not a control; its fill identifies no
  control or state". The title keeps the body text colour (`#CAC4D0`, 9.05), as in
  light.
- Owner-pending: the server's default calendar title colour (a Draft 1 row), the calendar month title
  above: "accepted: product default saved with each dashboard; fixed at the source (Draft 1),
  owner-pending". Also in Draft 1, owner-pending: a dark-marked dashboard keeps the default black text
  and icons (the calendar arrows 1.57, calc table cells 1.53-1.58).
- Known limit: The viewer's Format panel renders as dashboard content in the dark shell (light panel);
  not in this feature, see feature request #84347.
- Known limit: On a multi-tenant server reached by a host or path that names no organization, the
  login page follows the site default, not the user's organization.
- Known limit: The workspace chooser, also for a signed-in user, and the signup and error pages for
  a visitor who isn't signed in behave the same way.
- Follow-ups: each PR's Known limits in its body; the light-only rows of Draft 1 are Bug #85041.
  The follow-ups filed at the end are #85031-#85051, #85231, #85233 and #85234.
- Done in PR22: the EM control for the setting and the lock, and the rollout gate's removal.
- Done: gate M, run on the epic after PR22 merged (2d11fade9e; it also covers #84908), and the
  multi-tenant org-scope check (#85018, 2026-12-23). The before-release check is signed: M4, the
  release note against the build, at dea9a91110 (2026-12-23).
- Build order: PR19b, then PR19a. The letters are names, not sequence. PR20 (the server pages and
  the cookie) follows PR19a, PR21 (the Preferences Appearance and the lock) follows PR20, and PR22
  (the EM control and the release) follows PR21.

**PR7 palette** (Feature #80673; decisions and reasoning in
[2026-11-20-shell-palette-pr7-decisions.md](2026-11-20-shell-palette-pr7-decisions.md)):

- D1: danger button hover, focus and press is a white label on `#B03A3A` (shell only).
- D2: light focus ring is solid `#B4610F`, keyboard only (`:focus-visible`), with a 2px gap on filled buttons.
- D3: dark focus ring is solid `#F0A75A`.
- D4: the dark neutrals are final, no change.
- D5: the Text layout designer Text chip is unchanged.
- D6: selected fill is `#DFD9CC` light and `#4A4750` dark.
- D7: hover is one fixed grey per surface, with the beige midpoint `#E8E4DB`.
- O1: grey text on selected rows is `#5F5E56` in the light shell; in dark it takes the default text
  colour since #8920 (`0a9da429f7`), 5.34:1 (`_shell-dark.scss:654-673`). The PR7 record's "dark is
  accepted and tracked" is stale (see Status).
- O3: custom-themed pages keep today's colours, including D1.

### Rollout

Released in PR22: exposed in EM Look and Feel ("Portal and Composer", see "The EM control") and in
Preferences. The shell default stays light (`portal.shellDark=false`) and users may choose
(`portal.shellDark.locked=false`). The Preferences Appearance row is offered to every named user, and
since #85038 to the guest with security off, on a portal with no custom theme and no Custom CSS;
PR21's gate (offered only where the org default was dark or a choice was stored) is removed. Before
PR22 the setting was hidden, default off, so that a partial conversion (light text on a hard-coded white surface) never
reached users.

Build order:

1. **Phase 1, portal:** token block and early apply, then portal chrome, then dialogs and remaining
   screens with the color audit.
2. **Phase 2, composer:** the composer is served by the same server template, so it already gets the
   class with no app change; then composer-only surfaces: editor canvas and its background,
   binding, format panels, the VS wizard, and the worksheet editor. Many dialogs and widgets are
   shared with the portal, so phase 1 converts part of the composer too.

Phase 2's open items (the AI vendor's chat view, the owner-pending Draft 1 rows) ship as named known
limits (user ruling 2026-12-21, gate B row B2; see Status).

## Deferred

- **Per-viewer re-resolve of dashboard content.** Not viable cheaply: dark values are persisted in
  shared assembly formats, about 30 render-time reads would need a viewer context, and restore,
  export and the scheduler would have to stay on the stamp. If revisited, apply the viewer mode to a
  per-session render clone re-seeded under a viewer flag, never to the shared assembly. A narrower
  alternative, switching only the browser-side `vizDark` styling for a viewer, is untested and leaves
  charts and tables as stamped. Not checked: the chart tile endpoint.
- "Match system" (`prefers-color-scheme`). Nothing follows the OS today.

Dropped, not deferred (user, 2026-12-23, #85036): a dark diverging ramp, because Variance is already
tuned for both surfaces, and the `--vivid-series-dark-*` / `--family-series-dark-*` palette families
of the Phase 9B plan. The dark sequential ramps shipped; see "How it works today".

## Validation

Checks to run in the Phase 10 pass:

- legacy (unmarked) dashboards are unchanged with the gate on or off, in light and dark orgs
- light-stamped modern dashboards are unchanged when an org turns Dark Mode on
- dark-stamped dashboards are correct on tables, crosstabs, charts, title bars, KPI and output
  widgets, selection and input controls, calendar, slider, image placeholder and the palette
- switch-mark, Modernize and Revert round-trip a dashboard without mixed light and dark values;
  author-set (USER or CSS tier) formats are preserved
- PDF, PPT and PNG export follows the stamp; Excel stays readable; scheduled and emailed output
  matches interactive export
- a light PDF export of a dark dashboard is light, leaves legacy and light-stamped content
  unchanged, does not alter the stored dashboard, and matches between interactive and scheduled export
- bookmark and saved-state restore keep the stamp's values
- a dark dashboard is readable in a light shell and in a dark shell; tooltips and the mini-toolbar
  follow the assembly, not the org (a tooltip from a dark-marked assembly is dark in either shell;
  one from a light or unmarked assembly is attached to the page body and, like other popups, takes
  the shell's palette, so it is dark in a dark shell; annotation tooltips are the exception in
  either shell and for any mark: they keep the annotation's own fill, white by default)
- shell dark, checked at the end of each phase and again before release: every converted screen is
  readable, with no light text on hard-coded light surfaces, and no flash of light before first
  paint; at release, no portal or composer screen is left unconverted (gate M and the
  before-release check, both done)

Existing coverage: per-resolver unit tests set `viewsheet.darkMode`. The only manual dark script is
Group F of `docs/superpowers/plans/2026-08-24-palette-revert-manual-tests.md` (palette and revert),
with no recorded results found.

## Other gaps found

- `inetsoft.portal.themeId` is read by the enterprise theme resolver, but nothing in the repository
  sets it, and it selects custom CSS themes rather than dark.
- Closed in PR20: the signup, signup detail, restricted and error pages rendering light after a dark
  login, and the stale cookie that kept the login page and `/` dark after the setting was turned off.
- Out of scope, found during PR22, not caused by it: Composer layout editor, narrower windows: choosing
  a longer layout name scrolls the pane sideways (both shells); in dark the Layout list text fades.
  (route: #9831's owner); the local sweep tool's capture gaps (the print layout header edit view, the
  Options script editor, `ws-dlg-condition` capturing a snapshot info dialog, and `focus-*` frames
  with no ring; focus rings are proven by the PR7 and PR19b specs); and one #80673 shell spec failing
  at the epic tip `2cc9f1f37f`, not from PR22 or #80673 (`test:portal`):
  `web/projects/portal/src/scss/shell-dark-shared-widgets.spec.ts` "colour palette popover (PR18 Task
  3) > cp-color-pane.component.scss > keeps the light palette", gone stale from #9837 (`7b14f77e2e`,
  the colour picker's 1px edge) (route: the epic owner).

## Relationship to older docs

The Phase 9B plan and the roadmap are historical records. They were written before implementation
and have deliberately not been edited, except for a banner at the top of the 9B plan pointing here.
Where they disagree with this doc, this doc wins. Known differences:

- **Selection mechanism.** The 9B plan's Task 0 asks how dark is selected and floats
  `prefers-color-scheme`, a body class, or an org/theme flag. In the code, dark is selected per
  assembly by its `VizMark`, and nothing follows `prefers-color-scheme`.
- **Export scope.** The 9B plan recommends live-only dark with exports staying light. The code
  follows the stamp, and a PDF export can be made light per export. See Exports.
- **Shell-owned dark neutrals.** The 9B plan defers these to an unscheduled "shell dark-mode
  initiative". They are now covered in "Shell dark" above.
- **Status.** The 9B plan says "NOT STARTED". Its Tasks 1 to 4 have corresponding code and unit tests.
  Task 5 (validation) has no recorded results, and the roadmap's Phase 10 section lists no dark
  checks. The checks are in Validation above.

## Basis and limits

This doc comes from a targeted code audit on 2026-11-06, not a full reconciliation against the 9B
plan. Verified by reading code: the mark and `VizContext` flow, the org-scoped setting and its
fallback, the seeding mechanism, the export clone-and-swap path, the scheduler's use of the same
exporters, the existing shell and viz tokens, and what the Preferences dialog stores. Not verified:
the chart tile endpoint and any other places the implementation differs from the 9B plan. Treat the
statements here as accurate for the areas listed and as unchecked elsewhere.

Update, 2026-11-16 (shell dark verification): how the portal HTML is served, the Print button and the
third-party widgets were checked and are described above.

## Related

- [visualization-phase9b-dark-mode-implementation-plan.md](visualization-phase9b-dark-mode-implementation-plan.md): original task list (historical)
- [visualization-implementation-roadmap.md](visualization-implementation-roadmap.md): Phase 9B and Phase 10
- [visualization-palette-swatches.html](visualization-palette-swatches.html): dark token source of truth
- [theme-strategy-overview.md](theme-strategy-overview.md): shell, composer and visualization layering
- [2026-09-18-per-dashboard-viz-override-design.md](2026-09-18-per-dashboard-viz-override-design.md): per-dashboard mark override
