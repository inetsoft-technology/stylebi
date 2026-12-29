# Gauge modernization: research findings (v2, recency-focused)

Researched 2026-12-17, **before** looking at our implementation. Mockups: `gauge-mockups.html` (same folder).

**Recency rule for this revision:** the evidence base is sources dated within about the last 12 months (Dec 2025 - Dec 2026). Older material (Few 2006-2013, Tableau 2015, Peltier, Junk Charts, Eager Eyes) appears only in the "old arguments" section and is tested against current evidence, not relied on. Every source is dated below. Where I could not confirm a date, it says so.

## Bottom line

1. **The old blanket "gauges are bad" argument is weaker than it used to be.** The newest controlled study I found (Frontiers in Psychology, Oct 2025) found the *semicircle* gauge was the fastest and most accurate of four forms, with the *full circle* the worst. The old objection that "gauges give no context" is being answered by vendors with sparklines, threshold bands and targets (Grafana 12.4, Jan-Feb 2026).
2. **The old arguments that still hold:** gauges cost a lot of space per number, show little history, and are overused. Every 2026 practitioner source repeats this, so a gauge has to earn its place.
3. **What "modern" means in 2026 releases:** rounded caps, adjustable thin strokes, gradients, a status-colour glow *behind* the number instead of recoloring the text, endpoint markers, in-gauge sparklines, notched/ruler tracks that light up, and sweep animations with *no bounce* that respect reduced motion.
4. **Product implication:** ship a gauge *family* with a **semicircle 180° as the default**, plus a number+delta+sparkline KPI card and a bullet variant for dense layouts. Treat full-circle rings as completion-percentage-only.

## Current evidence (dated, last ~12 months)

### Controlled studies

| Source | Date | What it found | Caveats |
|---|---|---|---|
| Liu & Shen, *The effects of dashboard design form on driving information reading performance under different time pressures*, [Frontiers in Psychology](https://www.frontiersin.org/journals/psychology/articles/10.3389/fpsyg.2025.1635951/xml) | 2025-10-30 | Four gauge forms, 30 participants, 8,047 trials. Mean error / reaction time: semicircle 0.94 / 2,253 ms, horizontal bar 1.01 / 2,322 ms, vertical bar 1.18 / 2,604 ms, **circular 1.29 / 2,830 ms (worst)**. Fill-bar or fill+pointer gave lower error than pointer alone. Coarser scale (units of 10) was read faster with no accuracy loss. | Static lab task, 30 Chinese postgraduate students, driving-dashboard context. The paper's text claims semicircle beat horizontal bar at 4 s, but its own post-hoc table shows that pair is not significant (p = 0.377). So "semicircle ≈ horizontal bar, both better than full circle" is the safe reading. 240° was not tested. |
| *Smartwatch activity visualizations* (bar, radial bar, donut, multi-donut), [Computer Graphics Forum 44](https://diglib.eg.org/handle/10.1111/cgf70224), DOI 10.1111/cgf.70224 | 2025 | Radial bar and multi-donut were most effective for perceiving completion ratio and time per activity. Data placement significantly affected performance. | I read the abstract only (full text returned 403). Smartwatch context, not business gauges. Supports rings for *completion ratio*, not for general KPIs. |

### Vendor and tool releases (what the market is shipping)

| Source | Date | Relevance |
|---|---|---|
| [Grafana 12.4 release](https://grafana.com/blog/grafana-12-4-release-all-the-latest-features/) and [revamped gauge note](https://grafana.com/whats-new/2026-01-19-revamped-gauge-visualization/) | Blog 2026-02-25 (note URL dated 2026-01-19); public preview behind `newGauge` | New circular style, **sparklines** (makes gauge "a more useful alternative to the stat visualization"), **gradients**, rounded bars, configurable bar thickness, endpoint markers, new text modes, and **center glow** (status color behind the text, because recoloring the text itself could be illegible in some themes). Status: public preview in 12.4; **GA with Grafana 13 on 2026-02-24** (see round 3). |
| [Highcharts 13.0.0 changelog](https://changelog.highcharts.com/highcharts/13.0.0/) | 2026-06-11 | "Major design facelift" of gauge and solid-gauge defaults, aimed at good-looking gauges from minimal configuration (including by AI agents). Specific visual changes are not listed in the source. |
| [bklit gauge dials changelog](https://bklit.com/changelog/2026-11-08-gauge-dials) | 2026-11-08 | Notched track, ruler ticks that **brighten as the fill passes them**, needle styles, zones as thin band or fill, sector gradient, glow, center disc, linear orientation. Sweep "on a spring with no bounce"; value changes continue from the current position; reduced motion shows the value immediately. A small library, so it is a design signal, not an industry standard. |
| [Apache ECharts changelog](https://echarts.apache.org/en/changelog.html) | 6.1.0 listed 2026-05-18 | Gauge `progress.color` supports `'auto'`. Minor. |
| Tableau: [Radial viz extension (Tableau notes, Jan 2026)](https://www.tableau.com/2025-3-january-features), [Donna Coles, 2026-03-30](https://donnacoles.home.blog/2026/03/30/can-you-create-a-gauge-chart-with-tableau-extensions/) | 2026 | **Still no native gauge.** Gauges are built from the Radial extension (180° total angle, 270° start). The author notes the gauge object wastes vertical space because it doesn't shrink to a half circle. A [Tableau Exchange gauge extension](https://exchange.tableau.com/products/1112) offers semicircle, full circle, speedometer-with-needle and traffic-light layouts. KPI display in Tableau Next goes through *metrics* (KPI cards), not gauge marks. I could not confirm a Tableau Next radial/gauge announcement; sources conflict on dates. |
| Power BI 2026 monthly updates ([Aug 2026 summary](https://gulfbianalytics.com/power-bi-august-2026-update/), [Oct 2026 summary](https://datatraining.io/blog/power-bi-update-oct-2026-hot-take)) | 2026 | **No native gauge changes found.** Investment went to the card visual, donut center values, and visual style presets. Third-party summaries, not Microsoft pages. Net: the market gap for a well-designed native gauge is still open. |
| Figma: [Charts plugin](https://www.figma.com/community/plugin/1686588282393830276/charts-pro), [Config 2026 recap](https://www.uwarp.design/blog/figma-config-2026-recap-code-motion-agent) | 2026 | **No native Figma gauge.** Gauge/radial come from community plugins and kits (e.g. Untitled UI activity gauges, undated). Config 2026 focused on motion, Dev Mode and MCP code output. Relevant takeaway: designers bind chart colors to a dedicated chart variable collection (design tokens). |

### Practitioner guidance (2026)

| Source | Date | Position |
|---|---|---|
| Plotly, Chris Parmer, [Gauge Charts: A Complete Guide](https://plotly.com/blog/gauge-chart-guide/) | 2026-10-24 | Use a gauge when "a single KPI against a known target or official bands is the whole message"; otherwise avoid, because gauges "take a lot of space for one number and show no history." Alternatives ranked: bullet gauge for a KPI panel; number+delta; number+delta+sparkline; line with target. **Rates donut/progress rings worse than angular gauges** (a ring implies share of a whole). Set the axis range on purpose, not default 0-100. Show target as threshold and measure delta against it. Use bands only where they mean something. Color deltas by good/bad per KPI. |
| Geckoboard, Sam Gane, [Data visualization for TV dashboards: a teardown](https://www.geckoboard.com/blog/data-visualization-for-tv-dashboards-a-teardown/) | 2026-03-25 | Gauges are popular but often used to make a number look interesting; repeated gauges signal that a simpler visual would work. Prefers number + comparison/status indicator. Cites Cleveland & McGill (1984) for angle vs. length. |
| Think Design, Stuti Mazumdar, [Dashboard Design in 2026](https://think.design/blog/dashboard-design-in-2026-dos-and-donts/) | 2026-03 | "Single-value gauges look impressive but often waste a lot of space for very little information." Suggests sparklines, bullet charts, small multiples. Full accessibility section: contrast, keyboard, screen reader, and pairing color with icons/labels/patterns. |
| Domo and Klipfolio gauge guides (both [Domo](https://www.domo.com/learn/charts/gauge-chart), [Klipfolio](https://www.klipfolio.com/blog/gauge-visualization)) | Undated in results; surfaced in 2026 searches | 3-5 threshold zones, avoid red/green-only, same min/max and thresholds for the same KPI everywhere, arc for single percentages, one metric per gauge. Vendor marketing content. |
| Dark-mode and glow trend pieces ([Muzli](https://www.muz.li/blog/best-dashboard-design-examples-inspirations-for-2026), [DEV Community](https://dev.to/thekitbase/saas-dashboard-design-trends-in-2026-with-examples-121m), [FuseLab](https://fuselabcreative.com/ui-ux-design-trends-2026-modern-ui-trends-ux-trends-guide/)) | 2026 | Dark-first design is common in SaaS; glowing accents on dark cards appear in showcases but no source treats glow as a formal trend. FuseLab argues dark mode is mostly preference, and that dark mode should be redesigned, not inverted. Low-rigor sources. |

## Old arguments vs. current evidence

| Old argument (source, year) | Status in late 2026 | Evidence |
|---|---|---|
| "Angles are read less accurately than lengths, so gauges lose to bars" (Cleveland & McGill 1984; Tableau 2015; Few) | **Partly outdated.** Still repeated in 2026 guides, but the Oct 2025 study shows semicircle gauges matching or beating horizontal bars on speed and accuracy. Full circles are the weak form. | Frontiers 2025 |
| "Gauges have no context / no trend" (Peltier ~2008) | **Addressed by the market.** Sparklines, target ticks and threshold bands are now standard options. The argument holds against a *bare* gauge. | Grafana 12.4, Plotly 2026 |
| "Gauges waste space" (Few 2006; Dundas figure ~51k vs ~14k px) | **Still true.** Every 2026 practitioner source repeats it. Tableau's 2026 extension tutorial shows the same wasted space. Mitigate with semicircle shape and the bullet/KPI-card variants. | Plotly, Geckoboard, Think Design, Coles |
| "Skeuomorphic chrome is noise" (Few; Kosara) | **Confirmed by what vendors shipped.** None of the 2026 redesigns add bezels or 3-D; they thin strokes and add data (sparklines, bands). | Grafana, Highcharts, bklit |
| "Use bullet graphs instead" (Few; Tableau) | **Still recommended** for multi-KPI panels (Plotly 2026), but Few's own testing claim is from the archived 2000s material; Perceptual Edge appears inactive. | Plotly |

Few's and Peltier's writing is archive material (Perceptual Edge appears to be dormant). I found nothing from Nathan Yau, Cole Nussbaumer Knaflic, Datawrapper, Flourish or Observable on gauges in the last year.

## Updated design rules

1. **Default to a 180° semicircle** with a visible fill *and* pointer/endpoint marker (Frontiers 2025). Avoid full-circle gauges for reading values; use rings only for completion percentage (Plotly 2026, Frontiers 2025, CGF 2025).
2. **One KPI, tied to a target.** No target, no gauge. Deliberate axis range (Plotly 2026).
3. **Coarse scale labels** (ends and midpoint, or units of 10) read faster at no accuracy cost (Frontiers 2025).
4. **Zones as a thin outer band**, 3-5 max, only where they mean something (Grafana, Domo, Plotly).
5. **Big center number** in tabular figures; status as a glow *behind* the number, not recolored text (Grafana 12.4).
6. **Add context in the same footprint:** optional sparkline, delta vs. target/previous period (Grafana 12.4, Plotly, Geckoboard).
7. **Status never by color alone:** icon + label (Think Design 2026; WCAG).
8. **Color deltas by good/bad per KPI**, not by direction (Plotly 2026).
9. **Motion:** one-time sweep, no bounce, value changes continue from current position, instant under `prefers-reduced-motion` (bklit Nov 2026).
10. **Glow, endpoint glow and gradients in dark mode first** (Grafana limits endpoint glow to dark mode). Design dark mode, don't invert (FuseLab).
11. **Same KPI = same scale and thresholds everywhere**; cap groups of rings at 3 (Domo; Untitled UI).
12. **Offer alternatives in the family:** KPI card (number+delta+sparkline), bullet gauge, segmented/linear. Multiple identical gauges on one dashboard are a smell (Geckoboard 2026).

## What changed in the mockups after this revision

- Semicircle 180° is now card 1 and labeled the recommended default; the 240° arc is labeled unproven.
- Endpoint pointer dot is always visible (fill + pointer = lowest error).
- Needle sweep no longer overshoots (bklit: spring, no bounce).
- Ring card now restricts rings to completion % and cites the evidence against general use.
- New card 9: number + delta + sparkline KPI card.
- New card 10: notched ruler dial with centre glow (bklit, Grafana 12.4).

## Round 3 addendum: visual evidence, standards, and our own tracker

I did not run any competitor products locally.

**Tension to resolve:** current products (Grafana 13, Mantine) default to ~240° arcs, while the one controlled study (Frontiers 2025) found 180° best and tested no 240°. Both facts are real. Product practice shows what users expect; the study shows what reads fastest. Suggestion: default to 180°, offer 240° as an option, and test both with our users.

### New or corrected research evidence

| Source | Date | Finding |
|---|---|---|
| [Exploring the Design Space of Glanceable Smartwatch Feedback Displays](https://mhealth.jmir.org/2026/1/e81972), JMIR mHealth and uHealth | 2026 (listing shows July 2026) | Stylization significantly reduced the accuracy of progress assessments, and granularity affected accuracy non-linearly. I could not open the full text (fetch returned nothing); this is from the search abstract. Supports "keep it plain; don't over-decorate" for any gauge that must be read precisely. |
| [Nielsen Norman Group, dashboards and preattentive attributes](https://www.nngroup.com/articles/dashboards-preattentive/) | **2017-06-18, so it is old** | Says gauges are harder to interpret than linear graphs and recommends bullet charts. Moved to the old-arguments bucket; it was the "NN/g" claim I could not verify before. |
| [Mantine GaugeChart](https://mantine.dev/charts/gauge-chart/) | current v9.9.1 | `role="meter"` plus `aria-label`; the only gauge-specific accessibility guidance I found. |
| Accessibility standards (WCAG 2.2 SC 1.4.1 Use of Color, 2.1.1 Keyboard; chart roles via W3C SVG wiki, American Express data-viz guidance) | various | Color must not be the only cue; interactive chart behavior must work by keyboard; give the chart a text alternative or summary. I found **no authoritative source on reduced motion for chart animation** (WCAG 2.3.3 is the relevant criterion) or on `role="meter"` beyond Mantine's implementation, so those stay as our own rules. |
| Design systems (Carbon, Material, Spectrum, Primer) | n/a | **No gauge guidance found** in any of them. Only Fluent, Appian, Orange and Siteimprove publish gauge guidance, and it is thin. Not a gap in our search so much as a sign this is unclaimed territory. |
| QlikSense, Sigma, ThoughtSpot, Metabase, Superset | n/a | Nothing usable came back. Oracle Analytics added a native gauge in March 2025 (slightly outside the 12-month window). Not pursued further, per your guidance not to spend time on competitor testing. |

### What our own tracker says (Redmine, 247 issues match "gauge" in the subject)

I read the 100 most recently updated. These are internal QA/AI-agent bugs and fixes, not customer requests (no Feature-tracker issue mentions "gauge"). They are still informative about the **current implementation's constraints**, which any redesign has to respect:

- **A gauge has multiple "faces" (numeric face ids; face 90820 is a Bullet).** The existing face system already contains a bullet variant, so "ship a family" means extending an existing concept, not inventing one.
- **Zones are "ranges" with a small fixed number of slots and per-range colors, with a final-blend "Gradient" option.** Many 2026 bugs are about ranges and gradient: ranges over five are ignored (#78199), gradient and script-written ranges disagree (#78464, #78009, #78086, #76909), non-numeric colors can't be saved (#77585).
- **A Target value (`targetValue`) and a Number Range (min/max, increment) already exist.** Clearing the range should auto-scale but rendered a fixed 0-100 dial (#79720, #79996).
- **Gauges are scriptable** (ranges, rangeColors written from scripts), so any new visual options must stay script-addressable.
- **Export fidelity is a long-standing weak spot:** a gauge was cut off in PNG export (#67304), displayed badly in exports with specific faces and shadow (#57821, #57666), and the value didn't display correctly when exporting to other types (#58500).
- **Thermometer and sliding scale output forms were removed** (#76546), so the product has already been consolidating gauge-like components.
- **Title truncation differed between browsers** (#70592).

**Implication for the research:** animation and glow, which are central to the "wow" goal, only matter in the live viewer. Anything that must export to PNG/PDF/email (a core use for this product) needs a clean static rendering, so every effect needs a graceful static fallback. That is a design requirement I'd add to the rule list. Customer-facing data (support tickets, saved-dashboard usage, how many gauges per dashboard) is still not available to me; the Redmine MCP only helped with the QA backlog.

### Additional design rules from this round

13. **Static-first rendering.** Every effect (glow, sweep, sparkline) must degrade to a clean static image for PNG/PDF/email export.
14. **Zones stay within the existing range model** (fixed small slot count, per-range color, gradient option) unless we deliberately extend it.
15. **Keep `role="meter"`, an accessible name, and a text summary** on the SVG/DOM gauge (Mantine pattern; WCAG 1.4.1, 2.1.1).

## Gaps and honest caveats

- **No gauge-specific study beyond the Frontiers paper.** It is one lab study (n=30, driving context, static). Treat it as a strong signal, not settled science. The CGF paper's full text was not accessible.
- **Several 2026 figures come from search summaries of pages I could not open fully** (Tableau release notes returned 403 on one fetch; Power BI items are third-party summaries; Highcharts does not list its visual changes).
- **Not found:** a native Figma gauge, any Datawrapper/Flourish/Observable gauge guidance, anything on gauges from Yau or Knaflic, a Tableau Next gauge announcement.
- Vendor guides (Domo, Klipfolio, Plotly, Geckoboard) sell products; their advice is indicative.

## Older sources (kept for context only)

- Tableau, *Bullet graphs beat gauge charts* (2015): https://www.tableau.com/blog/bullet-graphs-beat-gauge-charts
- Stephen Few / Perceptual Edge archive: https://www.perceptualedge.com/blog/?p=160
- Peltier Tech, *Not gauges again*: https://peltiertech.com/not-gauges-again/
- Kaiser Fung, Junk Charts: https://tagteam.harvard.edu/hub_feeds/1979/feed_items/4790568
- Eager Eyes, *Data display vs. data visualization* (2012): https://www.eagereyes.org/blog/2012/data-display-vs-data-visualization
- Apple HIG Activity rings (usage restraint): https://developer.apple.com/design/human-interface-guidelines/activity-rings
- Untitled UI activity gauges (undated Figma kit): https://untitledui.com/components/activity-gauges
