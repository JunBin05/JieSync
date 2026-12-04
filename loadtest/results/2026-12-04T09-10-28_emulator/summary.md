# UM JieSync NFR 1 Load Test Results

- Date: Fri Dec 04 2026 17:10:28 GMT+0800 (Malaysia Time)
- Target: emulator (Firebase Local Emulator Suite)
- Project: um-jiesync
- Concurrent virtual users: 100
- Rounds: 3
- Photo thumbnail per submit: 60 KB, stored in ticketPhotos (not in the ticket)
- Active-ticket query limit: 200
- Node v24.15.0, win32

## Latency (ms)

| Operation | Requests | Errors | Min | Avg | p50 | p90 | p95 | p99 | Max | % < 3s |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| dashboard_load | 300 | 0 | 759 | 1239 | 1306 | 1472 | 1558 | 1607 | 1623 | 100.0% |
| submit_report | 300 | 0 | 82 | 472 | 459 | 706 | 792 | 861 | 877 | 100.0% |
| photo_view | 300 | 0 | 3 | 111 | 107 | 184 | 320 | 333 | 339 | 100.0% |

**Verdict:** PASS: p95 < 3000 ms, 0 errors
