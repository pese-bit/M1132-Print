# PrintJobManager regression tests

Run `bash tools/manager-test/run.sh`. The runner compiles the **actual** production
`PrintJobManager.java` with minimal test doubles in `src/`, not the Android runtime
or real `PrintJob`, USB, service, document holder or UI. Each scenario runs in a
fresh JVM; compilation and each JVM are bounded by GNU `timeout` and a timeout or
forced termination is a failure. The harness releases its latches and joins starter
and fake-engine threads before reporting success; fake-engine failures fail the run.

Scenarios (latches force the interleavings):

* `diagnostics` — diagnostics is refused while a started job holds its reservation,
  and granted after ownership is released.
* `two-starts` — two concurrent `start()` calls accept exactly one session and start
  one fake engine; the rejected caller gets `IllegalStateException`.
* `terminal-reentrant` — a terminal listener starts a second job synchronously; the
  first terminal cleanup is bound to its own session and does not stop or release
  the second one.
* `service-start-failure` — synchronous failure of `PrintJobService.start` rolls
  back ownership, delivers a FAILED terminal snapshot, leaves no timeout armed and
  the manager reusable.
* `service-rejected` — service callback refusal rolls back before any engine exists
  and the manager remains reusable.
* `service-timeout` — missing `startForeground` confirmation times out, rolls back,
  and a late confirmation is rejected.
* `cancel-before-service` — `cancel()` while waiting for confirmation releases
  ownership, stops the service, rejects late confirmation and still allows retry.

Scope: the fake `PrintJob` controls constructor/run pauses via latches. The Looper
double reports every thread as main and the Handler double posts inline; neither
enforces Android thread affinity. The service double only counts calls and does not
model foreground-service promotion or an actual `stopSelf`. These tests do not
establish Android lifecycle, real main-thread scheduling, USB behavior, real
cancellation of an active transfer, or cleanup while a USB thread is still alive.
