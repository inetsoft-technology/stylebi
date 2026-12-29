# Tier boards / integrated wall-display dashboards: widget conventions and embed contract

Reading key: **[LEAN]** = "tierboard" as lean-management tier/SQDC board. **[TILE]** = generic tiled/wallboard/integrated dashboard. Most vendor sources are marketing/practitioner blogs, not standards; ~15 tool calls used, so some pages were only seen via search summaries (marked "search summary").

## 1. What do tier boards display per metric; are radial gauges used or discouraged?

### Takeaway
[LEAN] Boards are built on status colour (red/green, sometimes amber), target vs actual, a short trend or run chart, "days since" counters and an action list. I found no lean or digital tier-board source that uses or recommends radial gauges. The only direct gauge guidance comes from general dashboard sources, which favour numbers, bullets and sparklines for multi-metric boards.

### Cited Findings
- [LEAN] Tulip's digital Tier 2 board is a summary tile per metric (Safety, Quality, Performance, Downtime), each red or green against company standards. Drilling into a metric opens a section with several charts, but the page names no chart types and doesn't mention targets, trend indicators or gauges. — [Tulip docs](https://support.tulip.co/docs/digital-tierboard)
- [LEAN] Practitioner descriptions use red/green, with amber for minor variance in some three-colour schemes. Trend is often kept in a separate section or as a "short trend" per row alongside open actions. "A red mark without an owner and a date is decoration." (search summary; no single standard found) — [search summary of vibe.us, Leading2Lean, iFactory, Fabrico results](https://vibe.us/blog/how-to-digitize-sqdcp-board/)
- [LEAN] Example KPIs by area: Safety (incidents, near misses, days without an accident), Quality (defects, scrap, rework, first-pass yield), Cost, Delivery (on-time delivery, schedule attainment), People (absenteeism, staffing). Status colour shows normal vs deviation. Digital boards add auto-updates, history, action tracking and integration. The article does not mention gauges. — [Fabriq, Aug 2026](https://fabriq.tech/en/2026/08/17/sqcdp-in-practice/)
- [LEAN] "Days since last incident" is the standard headline number for safety; the IHI board uses a count since last harm and pairs it with a run chart. Leanblog shows process behaviour charts (average plus natural process limits) on daily management boards. (search summary) — [ease.io SQCDP (May 2026)](https://www.ease.io/blog/sqcdp/), [IHI board tool](https://www.ihi.org/sites/default/files/IHITool_Visual_Management_Board.pdf), [Leanblog 2018](https://www.leanblog.org/2018/10/lean-daily-management-process-behavior-charts/)
- [LEAN] Valota's digital tier board integrates with Power BI, SAP Analytics Cloud and M365 Excel. This suggests boards are assembled from external data and visuals. (search summary) — [Valota](https://valota.live/?p=12225)
- [TILE] Geckoboard on gauges: they "rely on angles", which makes them "harder to read quickly, especially at a distance." They suit movement within a defined range or in/out of target. Several gauges usually mean a number with a comparison or status indicator would be clearer. — [Geckoboard TV teardown](https://www.geckoboard.com/blog/data-visualization-for-tv-dashboards-a-teardown)
- [TILE] Geckoboard support: gauges are better only "when there's a clear scale range" (e.g. CSAT 0-100%). Numbers with period comparison or goal are better for goal tracking and use space well. Out-of-range values distort a gauge. — [Geckoboard support](https://support.geckoboard.com/en/articles/8979585-when-to-use-a-number-vs-a-gauge-viz)
- [TILE] Klipfolio: "reduce gauge size so they don't dominate the layout" on wallboards. — [Klipfolio](https://www.klipfolio.com/articles/best-practices-large-screen-wallboard-tv-dashboard)
- [TILE] An OEE gauge is a recommended content type in one manufacturing TV guide (36-48 px value, 15 s refresh). This is a counter-example where a gauge is explicitly used. — [iFactory 55-inch rules](https://ifactoryapp.com/analytics-reporting/manufacturing-dashboards-55-inch-tv-design-rules)
- Few's bullet graph was designed to replace dashboard gauges and meters, giving a rich display in a small space. Domo says about 10 bullets fit in the space of one gauge. — [Few's spec via Telerik](https://www.telerik.com/docs/default-source/blogs-docs/bullet_graph_design_spec-pdf), [Domo](https://www.domo.com/learn/charts/bullet-graphs)

### Inferences
- A lean tier-board metric is essentially: status colour + number (actual vs target) + small trend + owner/action. A gauge covers only the first three at best, so a gauge-only widget would likely sit as one tile inside a board, not as the board's main vocabulary.
- Gauges survive where a single bounded KPI (OEE, %, utilisation) is the message.

### Gaps
- No LEI or Gemba primary source describing tile visuals was retrieved. Vendor sites (iObeya, Evocon, MachineMetrics) were not fetched, so I can't describe their widgets.
- No source found that explicitly says radial gauges are discouraged on tier boards specifically. Absence in descriptions is not a prohibition.

## 2. Legibility rules for boards viewed from a distance

### Takeaway
Fewer, larger, high-contrast elements, with the number first. Specific px values come from vendor blogs, so treat them as starting points.

### Cited Findings
- [TILE] Geckoboard: good TV dashboards have lower information density, larger fonts and high-contrast colours. Number, bar and line widgets are usually the most effective. (search summary) — [Geckoboard TV dashboards](https://www.geckoboard.com/tv-dashboards)
- [TILE] Klipfolio: aim for a figure to be readable in under 3 seconds, use suffixes (e.g. $34.2M), and move extra detail to a rotating dashboard. Browser zoom 150-175% for TVs within about 6 m. No numeric contrast ratio. — [Klipfolio](https://www.klipfolio.com/articles/best-practices-large-screen-wallboard-tv-dashboard)
- [TILE] iFactory (vendor blog): at least 24 px text on a 55" TV at 15 ft (16 px at 10 ft, 32 px at 20 ft); metric values 36-48 px; contrast at least 4.5:1; dark navy background; status via traffic-light colour plus status dot plus trend arrow, so shape carries meaning as well as colour. Max six data lines per screen. Refresh every 10-15 s for production, under 5 s causes flicker. It says nothing on animation. — [iFactory](https://ifactoryapp.com/analytics-reporting/manufacturing-dashboards-55-inch-tv-design-rules)
- [TILE] Mode recommends a darker background with strong contrast for office displays. (search summary) — [Mode](https://mode.com/blog/design-tips-for-office-displays/)
- [LEAN] Print vs digital: the Fabriq article gives no print or legibility guidance, and I found no source on print/PDF of digital tier boards. — [Fabriq](https://fabriq.tech/en/2026/08/17/sqcdp-in-practice/)

### Inferences
- A widget used on a wall needs: value text scaling with tile size, a status cue that is not colour alone, no animation needed to read it, and a high-contrast dark variant.

### Gaps
- No authoritative (non-vendor) distance/size standard found.
- No source on animation reliance. No source on colour-blind-safe tier boards beyond the shape-redundancy mention. Print/PDF of boards: no source.

## 3. Widget sizing inside boards

### Takeaway
Boards use small fixed-grid tiles, and I couldn't get hard pixel numbers for most tools. A widget must work from a small tile up to a TV-filling hero tile.

### Cited Findings
- [TILE] Power BI dashboard tiles: forum answers say the smallest tile has a 4:3 aspect ratio, sizing is by drag, and 1x1 is the minimum. No official pixel size found. (community posts, low authority) — [Power BI community](https://community.fabric.microsoft.com/t5/Service/Pixel-Dimensions-on-Dashboard-Tiles/m-p/189276)
- [TILE] iFactory layouts: single hero KPI at about 80% of screen, 2x2 card grid, 40/60 split metric+chart, six-row timeline. No pixel grid. — [iFactory](https://ifactoryapp.com/analytics-reporting/manufacturing-dashboards-55-inch-tv-design-rules)
- Klipfolio advises consistent heights for adjacent components. — [Klipfolio](https://www.klipfolio.com/articles/best-practices-large-screen-wallboard-tv-dashboard)

### Inferences
- The 150x100 px case in the brief is within plausible tile range, but I have no source for it. A widget there likely can only show number, status and a thin bar. This is my inference.

### Gaps
- Geckoboard, Klipfolio and Grafana grid dimensions were not found (Geckoboard teardown explicitly doesn't cover them). Grafana's 24-column grid was not verified in this session.

## 4. Integration contract for embedding a single widget

### Takeaway
Comparable embed products expose theme, transparent-background and event hooks. I did not verify a standard auto-resize protocol.

### Cited Findings
- MongoDB Charts iframe: `theme` param (light/dark, light default); inline `background: transparent` lets the host show through; dark theme needs a contrast check. (search summary) — [MongoDB Charts](https://mongodb.com/docs/charts/embedded-charts-options/iframe)
- Datawrapper render flags: `dark` (true/false/"auto") and `transparent` (background set to transparent). (search summary; page redirected, not fetched in full) — [Datawrapper](https://developer.datawrapper.de/docs/render-flags)
- Lightdash: single-chart embeds are a minimal read-only UI; the iframe sends window.postMessage events (filterChanged, parameterChanged, tabChanged, allTilesLoaded). A resize message wasn't seen. (search summary) — [Lightdash](https://docs.lightdash.com/embed/iframe)
- Klipfolio: display on a non-admin account to avoid extra controls; data updates automatically. — [Klipfolio](https://www.klipfolio.com/articles/best-practices-large-screen-wallboard-tv-dashboard)

### Inferences
- A reasonable contract mirrors these: transparent background flag, light/dark/auto theme flag, no title chrome option, event messages for load and click, and sizing that fills the iframe. Click-through and whole-board export/print contracts are not evidenced here.

### Gaps
- No source for click-through behaviour, whole-board PDF/print export, or auto-resize handshake. Refresh interval guidance is only from iFactory (above).

## 5. Do sleek minimal widgets beat classic gauges?

### Takeaway
Yes, per most sources I found, and all are practitioner or vendor opinion rather than empirical studies. Gauges remain accepted for one hero KPI on a bounded scale.

### Cited Findings
- Geckoboard: numbers with comparison/status beat gauges for goal tracking; multiple gauges signal a simpler visual would do. — [Geckoboard support](https://support.geckoboard.com/en/articles/8979585-when-to-use-a-number-vs-a-gauge-viz), [teardown](https://www.geckoboard.com/blog/data-visualization-for-tv-dashboards-a-teardown)
- Gauges hide trend (95% to 85% can still look fine), take the room of a KPI card with number, sparkline and target. Metabase says six gauges usually serve readers worse than six compact trend cards. Bullet charts are the usual replacement for multiple metrics. Colour bands can imply unjustified judgements, and the exact number should be shown with the needle. (search summary) — [Metabase glossary](https://www.metabase.com/glossary/gauge-chart), [Domo gauge guide](https://www.domo.com/learn/charts/gauge-chart), [Tableau: bullet graphs beat gauges](https://www.tableau.com/blog/bullet-graphs-beat-gauge-charts)
- Counter-view: one source recommends gauge or KPI card for a single hero metric on a top row, and gauges "communicate status rather than precision". (search summary) — [ThoughtSpot](https://www.thoughtspot.com/data-trends/data-visualization/gauge-chart)

### Inferences
- Supports the requester's lean toward a sleeker widget: number + target/delta + status + thin bar and optional sparkline, with a radial variant optional for hero use. This is an inference from vendor-biased sources, and none argues gauges outperform bullets.

### Gaps
- No empirical study or source later than 2026 specifically on gauges in tier boards. Stephen Few's book text was not retrieved. I found no source claiming gauges beat bullet graphs.
