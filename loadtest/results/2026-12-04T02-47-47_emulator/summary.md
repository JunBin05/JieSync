# UM JieSync NFR 1 Load Test Results

- Date: Fri Dec 04 2026 10:47:47 GMT+0800 (Malaysia Time)
- Target: emulator (Firebase Local Emulator Suite)
- Project: um-jiesync
- Concurrent virtual users: 100
- Rounds: 3
- Photo thumbnail per submit: 0 KB
- Node v24.15.0, win32

## Latency (ms)

| Operation | Requests | Errors | Min | Avg | p50 | p90 | p95 | p99 | Max | % < 3s |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| dashboard_load | 300 | 0 | 203 | 663 | 674 | 825 | 867 | 893 | 915 | 100.0% |
| submit_report | 300 | 0 | 14 | 193 | 181 | 329 | 346 | 385 | 639 | 100.0% |

**Verdict:** PASS: p95 < 3000 ms, 0 errors
