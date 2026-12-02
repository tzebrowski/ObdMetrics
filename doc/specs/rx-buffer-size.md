# Spec: Receive buffer size for long answers

2026-12-02 · branch `feat/larger-rx-buffer` · Status: implemented, live check pending

## Summary

**Problem.** A control unit with many stored DTCs answers `19 02` with a long multi-frame message. The connector reads
an answer into a fixed buffer of `BufferSize.DEFAULT` characters (384) and cuts off the rest ("RX buffer overflow!"
in the log), so DTCs past roughly the 40th were lost. Testing a longer answer also showed that a long DTC list could
reach the application only in part (see Implementation, item 3).

**Scope.** `StreamingConnector` (every live connection) and the DTC read path. `SniffingConnector` uses 10 times the
default and grows with it.

## Options

| | Option | What it does | Cost | Limit |
| --- | --- | --- | --- | --- |
| A | **Raise `BufferSize.DEFAULT`** (chosen) | 384 → 1536 characters for every answer | Response pool: 255 × 1536 B ≈ 392 KB per connection (was ≈ 98 KB), allocated once. Sniffing: ≈ 3.9 MB (was ≈ 1 MB). Each answer zero-fills its pooled buffer: 1536 B instead of 384 B, well under a microsecond | About 165 DTCs in one `19 02` answer; longer answers are still cut off |
| B | Grow only when an answer overflows | The read loop keeps reading into a larger temporary buffer when the fixed one fills before `>`, and returns that answer in a one-off response outside the pool, up to a hard cap (for example 64 × default) | No memory cost for normal answers; one allocation per long answer | Only the cap. Changes the read loop, the core path of every connection, so it needs the most testing |
| C | Size set through `Adjustments` | The application chooses the buffer size per connection, default 384 | As A, only for applications that raise it | Still one size for every answer; the application has to guess the maximum |
| D | Size per command | A DTC read command declares a larger buffer | Only that command | The read loop doesn't know which command an answer belongs to; needs plumbing for no gain over B |

**Why A.** One constant, no change to the read loop. The memory is allocated once per connection and is small next to
the rest of an Android app. B stays the way forward if real DTC answers ever exceed the new size (the log then shows
"RX buffer overflow!").

## Behaviour changes

| Area | Before | After |
| --- | --- | --- |
| Longest answer read whole | 384 characters (~40 DTCs in a `19 02` answer) | 1536 characters (~165 DTCs) |
| Answer starting with "SEARCHING..." near the buffer size | could throw `ArrayIndexOutOfBoundsException` (copied 12 bytes too many) | copied exactly |
| A long DTC list | could reach the application in part, the rest lost | delivered whole |
| Normal PID answers | unchanged | unchanged |

## Settings / keys touched

None. No API change: `BufferSize.DEFAULT` keeps its name.

## Implementation

1. `transport/BufferSize.java`: `DEFAULT = 16 * 96` (was `4 * 96`).
2. `transport/message/RawConnectorResponse.update()`: copies `to - from` bytes (was `to`). The receive loop wraps from
   offset 12 to skip "SEARCHING...", and the old length read past the answer and, near a full buffer, past the array.
3. `executor/DiagnosticTroubleCodeHandler.drainAccumulator()`: copies and clears the DTC set under the lock
   `accumulate()` holds. The decoder thread adds one reply's codes in a loop; the handler could copy the set in the
   middle of it, report only part of the list, and its `clear()` then dropped the rest. Short lists rarely showed it
   because the loop finished first.

## Backward compatibility

Nothing persisted. Applications see longer answers decoded whole, and slightly more memory per connection.

## Tests

- `DiagnosticTroubleCodeReadingTest.scheduleDtcReadWithLongAnswer` (20, 100, 160 DTCs): a generated multi-frame
  `19 02` answer through the mock adapter; every DTC must be reported. The 160-DTC answer is checked to be longer
  than the old 384 characters and shorter than the new default. Without the larger buffer the 100- and 160-DTC cases
  fail; without the lock fix the test fails intermittently (1 run of 3), as a race does.
- `transport/message/ConnectorResponseFactoryTest`: wrapping from offset 12 near the buffer size returns exactly the
  answer (threw `ArrayIndexOutOfBoundsException` before the fix); wrapping from 0 is unchanged.
- Full suite: 1241 run, 0 failures, 4 skipped.

## Risks and verification checklist

- [x] Unit tests pass.
- [ ] Live: read DTCs from a unit with a long list; the debug log shows no "RX buffer overflow!" and the count matches.
- [ ] Android: memory of a live session is unchanged to the eye (about +300 KB expected).

## Out of scope

Options B, C and D. The `colonsArray` (16 entries) in `RawConnectorResponse`, used only by the batch decoder; DTC
answers are read as text.
