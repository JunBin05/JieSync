# UM JieSync NFR 1 Load Test Results

- Date: Fri Dec 04 2026 10:47:44 GMT+0800 (Malaysia Time)
- Target: emulator (Firebase Local Emulator Suite)
- Project: um-jiesync
- Concurrent virtual users: 100
- Rounds: 3
- Photo thumbnail per submit: 60 KB
- Node v24.15.0, win32

## Latency (ms)

| Operation | Requests | Errors | Min | Avg | p50 | p90 | p95 | p99 | Max | % < 3s |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| dashboard_load | 300 | 0 | 1237 | 7818 | 5815 | 17175 | 17703 | 18131 | 18162 | 36.0% |
| submit_report | 300 | 0 | 21 | 978 | 664 | 2035 | 2344 | 4635 | 4762 | 95.3% |

**Verdict:** FAIL: p95 >= 3000 ms or errors occurred
