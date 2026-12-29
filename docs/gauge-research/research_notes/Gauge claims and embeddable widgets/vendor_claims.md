# Gauge claims and embeddable widgets: vendor claim verification (as of 2026-12-28)

## 1. Grafana revamped gauge (dates, features, bar gauge)

### Takeaway
PARTLY CONFIRMED. The preview, 12.4 and Grafana 13 GA claims hold, but the GA note's URL date (2026-02-24) conflicts with the real Grafana 13 release (2026-04-21). The GA note itself says only "now generally available", with no version number.

### Cited Findings
- Preview note (URL dated 2026-01-19): the page shows no explicit date. It says to enable the `newGauge` feature toggle and lists circular style, sparkline, gradient, center glow ("shows the current color as a transparent glow behind the text instead of recoloring the text"), rounded bars, configurable bar thickness, endpoint markers and new text display modes. Quote: "We've reimagined the gauge visualization to provide more options and several new variations." — [Preview note](https://grafana.com/whats-new/2026-01-19-revamped-gauge-visualization/)
- GA note (URL dated 2026-02-24): quotes "In January 2026, we released the revamped gauge visualization in public preview." and "This new experience is now generally available." It gives no version number and no feature list, and the page text shows no date other than the URL. The "tied to v13.0.0" claim is NOT confirmed on this page. — [GA note](https://grafana.com/whats-new/2026-02-24-revamped-gauge-visualization-is-generally-available/)
- Grafana 12.4 blog, published 2026-02-25. Section "Revamped gauge visualization": "Available in public preview in all editions of Grafana." CONFIRMED. — [12.4 blog](https://grafana.com/blog/grafana-12-4-release-all-the-latest-features/)
- Grafana 13 blog, published 2026-04-21. Section "Revamped gauge panel": "The updated gauge panel is now generally available in all editions of Grafana." CONFIRMED that GA shipped with Grafana 13. — [13 blog](https://grafana.com/blog/grafana-13-release-all-the-latest-features)
- Grafana 13 was unveiled at GrafanaCON 2026 in Barcelona (event 20-22 April). The press release is dated April 21, 2026. — [Press release](https://grafana.com/press/2026/04/21/grafana-labs-launches-grafana-13-at-grafanacon-2026-makes-open-observability-easier-to-run-at-scale/)
- DATE CONFLICT: the GA note's slug date (2026-02-24) is about two months before the Grafana 13 release (2026-04-21). The slug is probably the draft or creation date, and the 13 blog is the authoritative GA statement. The true GA date is therefore 2026-04-21 (Grafana 13.0). I found no separate 13.0.0 tag date, so that is not verified.
- Current gauge docs list: Style (Circle, which fills clockwise from 12 o'clock, or Arc); Show sparkline (default on); Gradient (Effects, default on); Segments (1-100, always flat); Segment spacing (0-1); Show thresholds ("a threshold band outside the inner value band"); Neutral value (fill start, defaults to min); Bar style (Flat or Rounded, only when segments = 1). Docs do not mention the `newGauge` toggle. The center-glow, bar-thickness and endpoint-marker options did not show up in this extraction, so they are unverified in the docs. — [Gauge docs](https://grafana.com/docs/grafana/latest/panels-visualizations/visualizations/gauge/)
- Bar gauge display modes: Gradient ("Threshold levels define a gradient across the bar"), Retro LCD ("split into sections that are either lit or unlit"), Basic (single colour by threshold). CONFIRMED. The docs mark no options as new. — [Bar gauge docs](https://grafana.com/docs/grafana/latest/panels-visualizations/visualizations/bar-gauge/)
- Grafana 13 added "panel styles" (public preview): "supported in time series, gauge, bar gauge, stat, and bar chart visualizations". The 13 blog does not mention a "trend" panel and does not say the bar gauge or stat was revamped. — [13 blog](https://grafana.com/blog/grafana-13-release-all-the-latest-features)

### Inferences
- A sound statement is "preview Jan 2026 (flag), in the 12.4 blog 2026-02-25, GA in Grafana 13 on 2026-04-21". Do not quote 24 Feb as a GA date.
- Segments, a threshold band and a neutral value are present in the current docs. The prior analysis's feature list is otherwise supported by the preview note.

### Gaps
- No exact 13.0.0 release-tag date. The "stat/trend panels" claim could not be checked beyond the 13 blog. The docs did not show glow, thickness or endpoint-marker options.

## 2. Highcharts 13.0.0 and 13.1.0

### Takeaway
13.0.0 date and facelift CONFIRMED. 13.1.0 NOT CHECKED (no fetch). No screenshots were obtained.

### Cited Findings
- Released June 11, 2026. Quote: "Default pane layout and design for gauges and polar charts has gone through a major facelift." Gauge and solid-gauge series, panes and radial y-axis got "more sensible defaults and major design facelift." Numeric solid-gauge `radius`/`innerRadius` now resolve as pixels (a breaking change; use '50%' for percentages). Other visual items: a new `palette` option set replaces the Adaptive theme (light/dark), improved entrance and exit animations, `dataLabels.distance`, a `contrast` data-label background, `chart.plotBorderRadius`. — [Highcharts 13.0.0 changelog](https://changelog.highcharts.com/highcharts/13.0.0/)

### Inferences
- The changelog does not describe the visual specifics (arc width, track colour, etc.), so "what visually changed" is only "defaults and design".

### Gaps
- 13.1.0 (claimed about 2026-09-17) not fetched. No demos or screenshots examined.

## 3. bklit gauge dials

### Takeaway
Feature list CONFIRMED, dated Nov 8, 2026. The library's credibility was not assessed (no star, download or maintainer data collected).

### Cited Findings
- Notched track is the default (`arcStyle` can be `solid` or `none`). The `ruler` prop adds ticks inside or outside the track, and "Ticks brighten as the fill passes them." Needle styles: line, gradient, triangle, polygon, with a `tip` option. Zones can be a thin band, a fill colour change (`zoneDisplay="fill"`), or both. A `glow` layer gives a soft bloom. Spring sweep: track fades in, then fill, needle and so on sweep "on a spring with no bounce", and mid-sweep value changes continue at the same speed. Reduced motion: "the gauge shows its value immediately." — [bklit changelog](https://bklit.com/changelog/2026-11-08-gauge-dials)

### Gaps
- Significance and adoption of bklit are unknown. Treat it as a design reference, not an industry signal.

## 4. Tableau

### Takeaway
NOT CONFIRMED, COULD NOT ACCESS the key pages. No evidence found of native gauge or bullet changes in 2026.

### Cited Findings
- A search of Tableau's 2026 feature pages surfaced Sankey chart, table colour values, groups and bins, map layout and viz and dashboard authoring enhancements as GA in Tableau Next. No radial layout, gauge or bullet item appeared in search snippets. — [Tableau 2026.1 (April)](https://www.tableau.com/2026-1-april-features), [July features](https://www.tableau.com/2026-2-july-features), [August features](https://www.tableau.com/2026-2-august-features)

### Gaps
- The July 2026 page returned HTTP 403 to fetch, so "Radial Layout GA in Tableau Next, July 2026" is UNVERIFIED. The Radial viz extension and metrics-as-KPI-cards claims were not checked. Native bullet and progress changes: none found, but not exhaustively searched.

## 5. Power BI

### Takeaway
PARTLY CONFIRMED. The Nov 2026 style presets claim is confirmed (GA). No gauge changes are visible in the Nov 2026 page. The other dated claims were not checked.

### Cited Findings
- Learn "What's new" page (updated 2026-11-29): "Add to style presets (Generally Available)": save visual formatting as reusable presets, set a default, and distribute them through themes. "Card visual trend charts" are in PREVIEW (trend axis: line, bar, column or shape map). Gantt updates mention progress-bar formatting (preview). No gauge item appears on the page. — [Microsoft Learn](https://learn.microsoft.com/en-us/power-bi/fundamentals/whats-new)

### Gaps
- Not verified: new card visual GA in Nov 2025 and donut centre value in Aug 2026 (search results listed the Nov 2025 feature summary and a Sept 2026 summary, but I did not open them). Note that the card trend chart is PREVIEW as of Nov 2026, which matters for the "KPI card with sparkline" comparison.

## 6. Mantine GaugeChart

### Takeaway
PARTLY CONFIRMED. Source shows `roundCaps` defaults to FALSE, not true as claimed.

### Cited Findings
- Source defaults: `min` 0, `max` 100, `thickness` 12, `size` 200, `startAngle` -120, `endAngle` 120, `roundCaps` false, `targetSize` 2. The root svg has `role="meter"` plus aria-valuenow, valuemin, valuemax and valuetext, with a fallback label "Gauge". The target is a short line across the arc, length thickness*1.5. Sections are sorted by value, drawn with butt caps, and round caps are applied only to the outer ends of the first and last section. — [GaugeChart.tsx](https://github.com/mantinedev/mantine/blob/master/packages/%40mantine/charts/src/GaugeChart/GaugeChart.tsx)
- Docs confirm the -120/120 defaults and role="meter". They state no `roundCaps` default, and the examples show it enabled. — [Mantine docs](https://mantine.dev/charts/gauge-chart/)
- Mantine also ships a BulletChart (a root `--bullet-size` variable controls the track height). — [Mantine BulletChart](https://mantine.dev/llms/charts-bullet-chart.md)

### Gaps
- The source was read via a summarising fetch, not a clone. The Mantine version and date were not checked.

## 7. Plotly gauge guide

### Takeaway
CONFIRMED (date and author), with a nuance. The guide recommends bullet gauges for KPI panels, and it ranks rings below angular gauges only implicitly.

### Cited Findings
- Author Chris Parmer, published October 24, 2026. Bullet gauges are "better for a panel of KPIs" and share "one 0-100% scale, which eight angular gauges couldn't". The angular gauge "takes the most space" and "works too, for one KPI on a big screen". The donut or progress ring is labelled "worse": "A ring reads as a share of a whole", so a ring with an arbitrary max "means nothing." — [Plotly guide](https://plotly.com/blog/gauge-chart-guide/)

### Inferences
- The "rates rings worse than angular gauges" claim is supported by the list order, not by an explicit rating.

## 8. Geckoboard and Think Design

### Takeaway
Think Design CONFIRMED in substance (date not verified). Geckoboard teardown NOT FOUND.

### Cited Findings
- Think Design "Dashboard Design in 2026: Do's and Don'ts": criticises single-value gauges for taking space, recommends sparklines, bullet charts or small multiples, and warns against 3D and heavy styling. This is per a search summary only. The publication date was not verified. — [Think Design](https://think.design/?p=2597)
- Geckoboard help centre (not the claimed teardown): gauges suit "progress toward a goal", and the gauge deliberately uses only red and green. — [Geckoboard gauge guide](https://support.geckoboard.com/en/articles/6055771-guide-to-the-gauge-visualization)
- ThoughtSpot suggests KPI cards, bullet charts or sorted bars instead of repeated dials. This is a snippet only. — [ThoughtSpot](https://www.thoughtspot.com/data-trends/data-visualization/gauge-chart)

### Gaps
- The Geckoboard "Data visualization for TV dashboards: a teardown" (2026-03-25) did not turn up in search, so it is COULD NOT ACCESS / not found.

## 9. Progress bars, bullet charts, KPI cards (Dec 2025 to Dec 2026)

### Takeaway
Coverage is thin. Only the items below were verified. Metabase, Superset, Sigma, Looker Studio, Qlik, ThoughtSpot, Tremor, MUI X and Observable Plot were NOT researched (tool budget exhausted).

### Cited Findings
- shadcn ecosystem: "Chart Card 26 - Bullet Chart" is a third-party Pro block (not official shadcn/ui) showing actual vs target with coloured performance ranges, created Jan 27, 2026. — [shadcnblocks](https://www.shadcnblocks.com/block/chart-card26). A community bullet chart is installable via the shadcn CLI. — [21st.dev](https://21st.dev/@isaiahbjork/components/bullet-chart.md)
- Mantine ships BulletChart (see section 6). Syncfusion and Kendo React ship bullet charts. A search found no bullet chart in MUI X Charts. — [MUI X Charts](https://mui.com/x/react-charts)
- Power BI card trend chart is in preview (section 5). Grafana panel styles are in preview (section 1).

### Gaps
- No visual-design notes (rounded ends, track, target tick, bands) or screenshots were gathered, and none of the listed BI products were checked. Embedding in broader dashboards or tier boards was not researched.
