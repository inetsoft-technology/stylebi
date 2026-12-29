# Perceptual/usability evidence: radial gauges vs linear progress bars vs bullet graphs

(Researched 2026-12-28. Verdict labels: CONFIRMED / PARTLY / NOT CONFIRMED / COULD NOT ACCESS. "Primary" = I read the paper text itself; "secondary" = only search-engine summary of the page.)

## 1. Liu & Shen, Frontiers in Psychology 2025 (DOI 10.3389/fpsyg.2025.1635951)

### Takeaway
CONFIRMED on every number (primary full-text read). Semicircle best, circular worst. But the study is a static in-lab driving-dashboard task with 30 Chinese postgraduates, not a KPI/BI task, and the paper gives no arc geometry.

### Cited Findings
- Published 30 Oct 2025, Frontiers in Psychology vol 16; 30 postgraduates (15M/15F, 22-25); 8,640 trials recorded, 8,047 (93.1%) retained — [Frontiers](https://www.frontiersin.org/journals/psychology/articles/10.3389/fpsyg.2025.1635951/full)
- Factors: time pressure 2,000 vs 4,000 ms; indicator (progress bar / pointer / progress bar + pointer); scale precision (units of 10, 5, 2); graphic form (vertical bar, horizontal bar, circular, semicircular) — same source
- Table 2 RT (ms) / mean absolute error: semicircle 2,253 / 0.943; horizontal bar 2,322 / 1.014; vertical bar 2,604 / 1.178; circular 2,830 / 1.286 — CONFIRMED exactly — same source
- Graphic form effect on RT: F(3,87)=12.73, p<0.001; form x time pressure on RT F(3,87)=5.26, p<0.01 — same source
- Semicircle vs horizontal bar at 4 s: Table 8 mean diff 0.19164, p = 0.377 (n.s.) — CONFIRMED that the table is non-significant; the text/table inconsistency is real (paper itself also has a text "p = 0.05" vs Table 4 "p < 0.05" mismatch and a mis-cited table) — same source
- Progress bar vs pointer AE: mean diff -0.20324, p<0.01 (progress bar lower error); combined progress+pointer did not differ from progress bar alone (p=0.996). Indicator on AE F(2,58)=13.31, p<0.001; no effect on RT (p=0.488) — CONFIRMED (the claim "progress bar or progress+pointer beat pointer alone" holds) — same source
- Scale precision: units of 10 RT 2,392 ms vs 2,576 (units of 5) and 2,539 (units of 2); AE 1.054 / 1.118 / 1.442; scale precision had no significant effect on AE (p=0.436) — CONFIRMED ("faster without accuracy loss"), though AE numerically rose at finest scale — same source
- Time pressure: 2,000 ms RT 2,934 / AE 1.353; 4,000 ms RT 2,067 / AE 0.855 — same source
- Geometry: the paper does NOT report arc span or angular geometry for circular vs semicircular, and (from my read of the extraction) I could not confirm pointer vs fill per form beyond the indicator factor being crossed with form. Characterisation of "what circular looked like" = NOT stated in text I could read (last 2,341 chars of page, likely refs, unread).
- Limitations stated: static lab, no vibration/lighting; Chinese university students only; only RT and AE measured (no eye-tracking/workload) — same source

### Inferences
- The "circular worst" result is a driver-dashboard result (speed-like numeric reading with scale). Circular probably a full ring where the semicircle has a shorter scale length; this is a guess, not verified.
- Bars (horizontal) were statistically close to the semicircle at 4 s, so this paper does NOT show radial > linear; it shows full-circle is worst and semicircle ~ horizontal bar. Weak support for "gauges are bad"; moderate support for "full-circle dials are worst, bar/progress fill beats pointer-only".

### Gaps
- Arc span/pointer rendering of each form not verified. No BI/KPI context.

## 2. Computer Graphics Forum 44, DOI 10.1111/cgf.70224 (Liu, Xia, Du, 2025)

### Takeaway
PARTLY / full text COULD NOT ACCESS. Title: "Comparative Study of Four Visualization Techniques and Positional Variations for Displaying Exercise Data on Smartwatches". Abstract (via search summary) says radial bar and multi-donut were most effective for completion percentage and minutes per activity, BUT bar charts were fastest on all tasks — an important nuance the prior claim omitted.

### Cited Findings
- Four techniques (bar, radial bar, donut, multi-donut); three tasks: count completed goals, estimate completion percentage, estimate exercise duration; also position of target item — [EG DL via search summary](https://diglib.eg.org/handle/10.1111/cgf70224) (my direct fetch returned HTTP 403; summary secondary)
- "Bar charts are superior in terms of task completion time across all tasks" — same record (secondary)
- Supplementary material at osf.io/5u2ph — my fetch returned only "OSF" (JS page, nothing readable)
- A news-style site reports 32 participants and that radial bars were slightly more accurate for percentage/duration — [the5krunner](https://the5krunner.com/2026/10/31/activity-rings-harder-to-read/) — low-quality secondary, unverified; it cites an unnamed "51-study review" (IEEE Xplore arnumber 11754952) I did not open.

### Inferences
- Taken together with Blascheck below: for watch-size completion tasks, linear bars are fastest, radial forms can be marginally more accurate in some tasks. Mixed, small effects.

### Gaps
- Sample size, effect sizes, actual numbers: not verified (paywall/403). Someone with browser access should open the EG DL page or OSF.

## 3. JMIR mHealth uHealth, Li, Newman, Klasnja, DOI 10.2196/81972

### Takeaway
PARTLY: claim matches the abstract as relayed by a search summary, but I could not open the article (JMIR page/PDF/preprint returned empty, PMC returned a bot check, UMich DeepBlue 403). Date: PubMed record reported as 23 July 2026, vol 14 (URL says 2026/1, i.e. issue label) — secondary.

### Cited Findings
- 202 MTurk participants randomised to 16 smartwatch display conditions (stylization x salience 2x2, granularity levels); step-goal displays — [JMIR](https://mhealth.jmir.org/2026/1/e81972) (via search summary only)
- High stylization reduced accuracy (+4.52 error points, P<.001) and lowered perceptions (comprehension P=.003, complexity P<.001, usability P=.001); granularity nonlinear: lowest error ~5-10%, sharp rise at 20%; salience no effect; previous smartwatch users less accurate (+7.46 pts) — [PMC13448195 via search summary](https://pmc.ncbi.nlm.nih.gov/articles/PMC13448195/) (page itself not readable)
- Earlier thesis/preprint version: 233 participants, "low stylization and high granularity better" — [DeepBlue](https://deepblue.lib.umich.edu/items/fae6cd17-562f-44ac-9fb0-7db0188f80ea) (summary)

### Inferences
- Supports "plain, un-stylised displays read more accurately" — relevant to a sleek widget; it is not a bar-vs-ring comparison.

### Gaps
- Exact date, what "granularity" levels/units mean, and whether any stimulus was a ring vs bar: not verified.

## 4. Blascheck et al. 2023 (IEEE PacificVis), Part-to-Whole Glanceable Visualizations

### Takeaway
PARTLY CONFIRMED (primary PDF read): 25% vs 27% is real but is Study 2 (digital + analog time); Study 1 was 24% vs 26%. Also report thresholds: bar faster by ~80 ms.

### Cited Findings
- Study 1 mean error: Bar 24% [23,25], Radial 26% [25,28], Text 31%; radial less accurate than bar by 2% [1,4]; radial slower by 79 ms [17,160] — [Blascheck 2023 PDF](https://tingying-he.github.io/assets/publications/papers/Blascheck_2023_Studies.pdf) (read via local pdftotext)
- Study 2: "Bar = 25% [24%, 26%] and Radial = 27% [26%, 28%]", bar lower by 2% [1,4] — same
- Study 3 (14 participants, stopped early due to Covid): only most extreme angle hurt; bar 25-26%, radial 25-28%; "no evidence of a difference" between bar and radial overall; "performance of Bar and Radial charts was quite similar, slight advantage for Bar (~80 ms) at cost of aesthetics"; radial rated more aesthetic — same
- Participants: Study 1 30, Study 2 30, Study 3 14 — same. Reading thresholds ~300 ms.

### Inferences
- Differences 2 points / <100 ms: practically negligible. Old-ish (2023) but still the best smartwatch-scale evidence.

### Gaps
- Smartwatch-sized stimuli (89x12 px bar); not wall displays.

## 5. Few's bullet-graph claim and Cleveland & McGill 1984

### Takeaway
NOT CONFIRMED (no primary data found). I found no published method/data for Few's claim; searches returned only vendor pages restating it. Cleveland & McGill is evidence about angle vs length on pies/bars, not gauges.

### Cited Findings
- Few's bullet-graph design spec (Oct 2013) states purpose: replace gauges/meters; contains no test results — [Perceptual Edge spec via Telerik](https://www.telerik.com/docs/default-source/blogs-docs/bullet_graph_design_spec-pdf) (via search summary)
- Vendor help text says "research has shown" bullets are interpreted faster, no study named — [Altair](https://help.altair.com/2023/panopticon/vizguide/onlinehelp/20_BulletGraph.htm) (unsourced)
- Cleveland & McGill 1984 (JASA 79:531-554) ranking: position > length > angle/slope > area; angle tested as pie; Heer & Bostock 2010 replicated via MTurk — [Heer & Bostock CHI 2010](https://homes.cs.washington.edu/~jheer/files/2010-MTurk-CHI.pdf). No gauge stimuli in these results (search summary).
- Old (1984, 2010) and not gauge studies; a needle's angle is a pointer position along an arc, arguably nearer "position on a non-aligned scale", so the inference is analogical.

### Gaps
- Original Few test not located (Information Dashboard Design book text not accessible). Treat as anecdotal.

## 6. Nielsen Norman Group, "Dashboards: Preattentive attributes"

### Takeaway
CONFIRMED date and quotes (primary), OLD (2017), and opinion/theory rather than data.

### Cited Findings
- Published June 18, 2017 — [NN/g](https://www.nngroup.com/articles/dashboards-preattentive/)
- "Angle, too, communicates quantitative information poorly."; car-style gauges "consume a lot of precious space"; "circular visualizations require a lot of space to communicate little information"; recommends "significantly better linear bullet charts"; "All of these charts fail to show the overall range of the scale, however." Progress bars not mentioned. — same

### Gaps
- No experiment reported.

## 7. Newer evidence: bar vs ring/arc at small size, distance, wall displays

### Takeaway
No 2025-26 study found directly comparing progress bars vs radial rings for KPI/goal completion in BI dashboards, nor any on wall/TV viewing distance. Closest: items 1-3.

### Cited Findings
- Older-adult glanceable study (arXiv 2024): radial possibly more suitable for single-value progress/completion, bars better for comparisons — [arXiv 2403.12343](https://arxiv.org/pdf/2403.12343) (search summary)
- 2024 survey of 80 smartwatches: radial bar most common, most preferred, authors suspect familiarity — [arXiv 2407.02012](https://arxiv.org/abs/2407.02012) (summary)
- Bar shorter perceived wait than ring (waiting-time perception, not readability) — [PsyCh 2023](https://onlinelibrary.wiley.com/doi/10.1002/pchj.698)

### Inferences
- Overall: evidence favours linear bars/bullets by small margins in speed/accuracy; full-circle gauges worst; semicircle ≈ horizontal bar; rings preferred aesthetically. Supports a lean, bar-first widget with optional arc/ring styling.
- For embedding in tier boards/dashboards, none of the studies address it; that is a design inference only.

### Gaps
- No distance/wall-display study found; no Dec 2025-Dec 2026 direct bar-vs-ring KPI study found.
