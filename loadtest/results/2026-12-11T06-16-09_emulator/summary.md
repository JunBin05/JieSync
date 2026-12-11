# UM JieSync NFR 1 Load Test Results

- Date: Fri Dec 11 2026 14:16:09 GMT+0800 (Malaysia Time)
- Target: emulator (Firebase Local Emulator Suite)
- Project: jiesync-yz
- Concurrent virtual users: 100
- Rounds: 3
- Photo thumbnail per submit: 60 KB, stored in ticketPhotos (not in the ticket)
- Active-ticket query limit: 200
- Node v24.15.0, win32

## Latency (ms)

| Operation | Requests | Errors | Min | Avg | p50 | p90 | p95 | p99 | Max | % < 3s |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| dashboard_load | 300 | 0 | 465 | 1068 | 924 | 1737 | 1792 | 1834 | 1846 | 100.0% |
| submit_report | 300 | 0 | 240 | 505 | 470 | 634 | 1030 | 1076 | 1103 | 100.0% |
| photo_view | 300 | 0 | 9 | 69 | 59 | 98 | 202 | 213 | 213 | 100.0% |

**Verdict:** PASS: p95 < 3000 ms, 0 errors
