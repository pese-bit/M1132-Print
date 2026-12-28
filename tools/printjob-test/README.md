# PrintJob release regression tests

Run `bash tools/printjob-test/run.sh` (JDK and GNU `timeout`). Exit 0 means all
assertions of the current release contract passed; a regression, timeout or
compilation error exits nonzero.

The runner compiles the **actual** `app/src/main/java/org/m1132print/PrintJob.java`
together with minimal Android and dependency doubles from `src/`. Each scenario
runs in a fresh JVM; compilation and every JVM are bounded by GNU `timeout`.
Latches and `join(8000)` are always released in `finally`.

`cancel-before` and `cancel-chunk` run the job with production `BulkTransferWriter`
and `JobOutcome`. The simulated USB sink counts data transfers before cancellation
and while a single 16 KiB transfer is in progress.

Paper status scenarios exercise `PrintJob.run()` with an empty tray (`0x28`, `0x38`),
a clear signal (`0x18`) and an unavailable status (`-1`). Only the explicit empty
signal must prevent both encoder startup and USB output.

Cleanup scenarios (private `release`/`ensureReleased` invoked via reflection):

* `blocked-pump` — a pump blocked inside fake `UsbPrinter.write()` makes the first
  `release()` pass return `false`; USB is not closed and no close observes a live pump.
* `blocked-close` — after the pump unblocks and dies, the next pass closes USB
  exactly once, after the pump is dead.
* `dead-pump` — with the pump already dead, one pass closes USB and calls
  `PageSource.endPage()` once.
* `trailer-failure` — a failing trailer write is swallowed and USB still closes.
* `trailer-once` — the PJL trailer is attempted at most once across repeated passes.
* `ensure-released` — `ensureReleased()` blocks while the pump is alive, does not
  close USB early, and closes USB exactly once after the pump terminates.

Scope: this is a narrow cleanup-contract test. Real `bulkTransfer`, `foo2xqx`
execution, status-reader/stderr-drain joins, Android runtime and hardware are not
exercised; the pump is a fake thread that blocks in the USB double.
