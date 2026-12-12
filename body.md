Follow-up to #9621, addressing its review points.

- `ChartObjectAreaBase`: a destroyed area is removed from the pending-paint queue, and the flush skips areas with no canvas (no retained destroyed areas, no stale entries across specs sharing a worker).
- `MiniToolbarService`: removes its window `resize` listener in `ngOnDestroy`.
- `VSChart`: the "reload requested" flag is cleared after 60 s if the model never arrives, so an unrelated later model isn't treated as the reload's.
- New/extended specs: paint batching (measure-before-draw, latest request wins once, one failing area doesn't stop others, destroyed/canvas-less areas skipped), listener removal, reload timeout.

Tests: vs-chart, mini-toolbar and new paint-batch specs pass; `ng lint portal` 0 errors.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
