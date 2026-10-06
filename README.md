# Smart Laundry Facility Simulation

Individual assignment for **Concurrent Programming (CT074-3-2)** at Asia Pacific University.

The program simulates a self-service laundromat with 6 washing machines, 4 dryers and 2 payment kiosks. 50 customers arrive at random times, and each customer is a separate Java thread. Customers compete for the machines, wait when everything is busy, deal with machine failures and pay before they leave. A JavaFX window shows the simulation as it runs. Every value on screen is read from the running threads; nothing is a scripted animation.

![Running simulation](docs/screenshots/normal-running.png)

*A normal run: washer drums spinning, dryers showing heat, a kiosk taking a card. Customers move left to right through washing, drying and payment; the board on the left shows where all 50 customers are.*

## Contents

- [Requirements](#requirements)
- [Technologies](#technologies)
- [How to build and run](#how-to-build-and-run)
- [Using the application](#using-the-application)
- [Architecture](#architecture)
- [How the concurrency works](#how-the-concurrency-works)
- [Usability (HCI) decisions](#usability-hci-decisions)
- [Assumptions](#assumptions)
- [Testing performed](#testing-performed)
- [Requirement checklist](#requirement-checklist)
- [Known limitations](#known-limitations)
- [Troubleshooting](#troubleshooting)
- [Project structure](#project-structure)

## Requirements

| Tool | Version | Notes |
|------|---------|-------|
| JDK | 21 (LTS) | Tested with OpenJDK 21.0.12 on Linux |
| Maven | 3.9.16 | Bundled through the Maven Wrapper (`mvnw`, `mvnw.cmd`), so no separate install is needed |
| JavaFX | 21.0.6 (LTS) | Downloaded by Maven |
| AtlantaFX | 2.0.1 | Theme library, downloaded by Maven |

An internet connection is needed the first time, so Maven can download its dependencies.

## Technologies

- **Java 21**, using only `java.util.concurrent` for the concurrency: `Thread`, `Semaphore`, `ReentrantLock`, `synchronized`, `AtomicInteger`, `CountDownLatch`, `ScheduledThreadPoolExecutor`, `ConcurrentLinkedQueue` and `CopyOnWriteArrayList`.
- **JavaFX 21** for the window.
- **[AtlantaFX](https://github.com/mkpaz/atlantafx) Primer Light** as the base theme (an open-source JavaFX port of GitHub's Primer design system). `src/main/resources/styles/app.css` keeps the base neutral (near-white background, white panels) and adds a soft colour tint to each of the three stages only.
- **Colour rule: one colour means one thing, everywhere.** Washing blue, drying apricot, paying lilac, queuing amber, failure pure red, "off" (offline machine, stopped, idle) white with dark grey, available machine green, customer left sand brown, simulation running teal, not arrived a dashed beige outline. Every state also has a text label, so nothing depends on colour alone. The event log stays black except for finished steps (washing finished in blue, drying finished in brown, payment finished in green) and failures in red.
- **Fonts** (all bundled under the SIL Open Font License in `src/main/resources/fonts`): Plus Jakarta Sans for headings, Inter for body text, JetBrains Mono for the clock, timers, customer IDs and the event log.
- **JUnit 5** for the automated tests.

## How to build and run

**From an IDE (easiest):** open the project folder in IntelliJ IDEA, NetBeans, Eclipse or VS Code (it is a Maven project, so the IDE downloads JavaFX and the other libraries itself). Then open `src/main/java/laundry/Main.java` and press Run. `Main` is a plain class that starts the JavaFX application, which is why it can be run directly; running a class that extends `Application` directly would fail with "JavaFX runtime components are missing", because JavaFX is not part of the JDK since Java 11.

**From a terminal:** all commands are run from the project folder. On Windows use `mvnw.cmd` instead of `./mvnw`.

```bash
# compile and run all automated tests
./mvnw test

# start the JavaFX application
./mvnw javafx:run

# build one runnable jar (target/smart-laundry-simulation.jar)
./mvnw package
java -jar target/smart-laundry-simulation.jar
```

If the project sits on a drive that does not keep the executable bit (NTFS or FAT on Linux), run the wrapper through the shell: `sh mvnw javafx:run`.

The simulation can also run without the window and print every event to the console:

```bash
./mvnw compile
java -cp target/classes laundry.app.ConsoleRunner                          # normal day
java -cp target/classes laundry.app.ConsoleRunner congested                # bonus scenario
java -cp target/classes laundry.app.ConsoleRunner breakdown                # extra scenario
java -cp target/classes laundry.app.ConsoleRunner congested --save-report  # also save a report to reports/
```

The packaged jar contains the JavaFX libraries for the operating system it was built on. To run it on another OS, build it on that OS.

## Using the application

| Control | Shortcut | What it does |
|---------|----------|--------------|
| **Scenario menu** | | Normal day (the assignment), Congested day (the bonus requirement) or Breakdown day (an optional extension, see below). The menu itself only shows the day names. |
| **Start** | F5 | Starts the selected scenario with 50 customers. Start and the menu are disabled while a run is in progress, so there can never be two sets of customers. |
| **Stop** | Esc | Asks for confirmation, then interrupts every simulation thread, returns all machines and ends the run. |
| **Reset** | Ctrl+R | Clears the screen after a run has completed or been stopped. |
| **Export report** | Ctrl+E | After a run, saves a text report (settings, all statistics, a table per machine, a table per customer and the full event log) straight into the project's `reports/` folder, named by date, time and scenario, e.g. `reports/laundry-report-2026-10-05_234937-normal.txt`. The header confirms where it was saved. |
| **Machine card** (click) | | Opens a small panel above the machine with its **all-time** record over every run on this computer (customers served, failed cycles, breakdowns, time in use, customers per run, first used), then a short summary of the current run and its recent customers. It updates live. |
| **Machine timeline** tab | | One row per machine and one bar per customer cycle, drawn from the event log; overlapping bars are machines working at the same time. The bottom panel grows while this tab is open. |
| **Customer tile** (click) | | Selects that customer: the journey panel shows every step they took, and the log can be filtered to them. Hovering a tile shows its full status. |
| **All events / Failures only / Selected customer** | | Filters the event log. |
| **Auto-scroll / Clear log** | Ctrl+L clears | Follow the newest log lines, or empty the log view. |

Closing the window during a run also asks for confirmation. In both confirmations the safe choice ("Keep running") is the default button, so pressing Enter by accident does no harm.

The window is laid out to follow a customer's journey from left to right, so someone watching the run can see where every customer is without reading the log. The left column holds the board of all customers, the selected customer's journey and the statistics; the three stages take the rest of the width:

1. Header: scenario, run status (Idle, Running, Completed, Stopped), the simulation clock and a progress bar showing how many of the 50 customers have been served.
2. Flow strip: how many customers are at each step right now, in journey order: not arrived yet, waiting for a washer, washing, waiting for a dryer, drying, waiting to pay, paying, left. A red counter on the right shows customers currently waiting to retry after a failure. The counts come from the customers' real states and always add up to 50.
3. Three stage columns sharing the main width: (1) Washing, (2) Drying, (3) Payment & exit, each in its own colour. Each column shows how many machines are busy and the average queue wait so far, its own queue (the customers waiting for that step, longest wait first) and its machines. Washers and dryers sit two to a row and fill their column. In the payment column the kiosks keep their natural size and the rest of the column lists the customers who have left (newest first, with the time they left and how long their visit took).

   Every machine is drawn simply, and it moves only while a customer is really using it: the washer drum rocks back and forth and then spins fast near the end of the cycle, the dryer window shows rising heat lines, and the kiosk takes a card into its slot. The time the customer has used so far is drawn around the machine's own outline. That is a ring around the washer's round door, a line around the dryer's square window, and a line around the kiosk's screen (which shows a coin with a dollar sign and who is paying, or "Ready" when free). After a fault the same outline counts down the reset in red.

   Under each drawing the card says in plain words what is happening ("Customer-12", "washing · 3.2 s left", "Free · last: C09") with a short status badge (FREE, IN USE, FAULT, OFFLINE, BROKEN). A machine that fails turns pure red and its ring or bar counts down until it is fixed; offline and broken machines are white and dark grey. In the congested scenario the payment column shows an amber alert with how many customers are stuck waiting to pay. The owner does not appear anywhere (no desk card, no statistics row, no timeline row) until the 30th waiting customer calls them; from then on the owner's desk appears across the full column width (larger than the broken kiosks) and the note says whether the owner is on the way or taking payments.
4. All customers: a compact grid with one tile per customer. Dashed until the customer arrives, amber while queuing (with the queue: "→ wash", "→ dry", "→ pay"), solid blue, apricot or lilac while using a machine (with its code, e.g. W3, D2, K1), red while waiting to retry after a failure, sand once they have left.
5. Customer journey: click any tile to follow that customer. Every step is listed in order with its duration: arrival time, each queue, each machine, any failure and retry wait, and the total. It updates live.
6. Statistics: the four required statistics in a 2 x 2 grid, with diagnostics below (failures, retries, longest queues, average queue waits, and the owner's status once the owner has been called).
7. Bottom tabs: the event log (wall-clock time, simulation time, customer, the thread that did the work, and the event; filterable) and the customer table.

![Machine failure](docs/screenshots/machine-failure.png)

*A washer failure in a normal run: the washer is pure red and its ring counts down to the reset, the customer's tile is red while they wait to retry, and the flow strip counts one customer retrying.*

### Normal scenario

Press **Start simulation**. Customers arrive every 0-3 seconds. A run takes about 1.5 minutes (test runs took between 1:15 and 1:36). When the last customer leaves, the panel switches to **Final statistics** and confirms that every machine is idle.

![Completed run](docs/screenshots/normal-completed.png)

### Bonus: congested scenario

Choose **Congested day** and press Start. Both kiosks show OFFLINE, so customers who finish drying queue at the payment area and the queue really grows. When the 30th customer joins it, that customer's thread calls the owner. You can see this in the log as `[Owner] [Customer-30-Thread] 30 customers are waiting ...`. The owner thread then travels in (3 s) and opens the **Owner-Desk**, a manual payment point that serves one customer at a time. The run takes a little over 2 minutes.

![Congested scenario](docs/screenshots/congested-owner-called.png)

### Extra: breakdown day

This scenario is **not** part of the brief. It is an optional extension, and the normal and congested days are unchanged. Choose **Breakdown day** and press Start. At random times between 15 s and 45 s, one kiosk and one or two washers break down for good. A machine that is idle goes out of order immediately. A machine that is in use (or resetting after a failure) first finishes its current customer's cycle, so nobody loses a machine halfway through. Out-of-order machines show a white and dark grey OUT OF ORDER badge with the time they broke, and customers carry on with the remaining machines. At least one washer and one kiosk always keep working, so the day can always finish. In a test run Kiosk-01 broke after Customer-20's payment and Washer-01 and Washer-04 broke a few seconds later; all 50 customers were still served (1:56).

![Breakdown day](docs/screenshots/breakdown-day.png)

*Breakdown day: Kiosk-01 and Washer-05 are out of order (white and dark grey), the flow strip counts only the 5 working washers, and the log shows the "faulty" warning before each breakdown.*

![Machine timeline](docs/screenshots/machine-timeline.png)

*The machine timeline during a normal run: every bar is one customer's cycle, so six washers, four dryers and two kiosks are visibly working at the same time.*

### All-time machine history

When a run ends (completed or stopped), every machine's totals for that run are added to `data/machine-history.properties` (created automatically, not committed). Clicking a machine shows these all-time totals, counting the current run live, so a washer that has served 1,000 customers over many runs says so. The console runner adds its runs to the same file. If the file is missing it starts from zero, and damaged entries are skipped rather than stopping the program.

## Architecture

```
laundry
├── Main.java     Start here: run this class from any IDE
├── app/          LaundryApp (the JavaFX application), ConsoleRunner (headless)
├── config/       SimulationConfig (all numbers in one place), DurationRange, Scenario
├── model/        Customer, CustomerState, JourneyStep, MachineStatus, MachineType, OwnerStatus,
│                 SimulationEvent, EventType, plus immutable snapshot records for the UI
├── concurrency/  MachinePool   - the resource manager (washers, dryers, payment points)
│                 CustomerTask  - what one customer thread does
│                 OwnerTask     - the owner thread in the congested scenario
├── service/      LaundrySimulation - lifecycle: start, completion, stop
│                 StatisticsService - shared counters
│                 EventLog          - structured event publishing
├── report/       RunReport (builds the text report), ReportExporter (reports/ folder, file names)
├── history/      MachineHistoryStore, MachineLifetime (all-time machine totals in data/)
├── ui/           SimulationController - wires the window to a simulation (FX thread only)
│   └── view/     FlowStrip, StageColumn, MachineCard, ExitPanel, CustomerBoard, JourneyPanel,
│                 StatisticsPanel, CustomerTable, EventLogPanel, CustomerStage (shared colours/labels)
└── util/         TimeFormat
```

The core (`config`, `model`, `concurrency`, `service`) does not import JavaFX. The same code runs the GUI, the console runner and the tests.

### Threads in one run

| Thread | Count | Job |
|--------|-------|-----|
| `Arrival-Generator` | 1 | Waits a random 0-3 s, creates the next customer and starts its thread |
| `Customer-NN-Thread` | 50 | Runs one customer: wash, dry, pay, leave |
| `Owner-Thread` | 1 (congested only) | Waits for the call, travels in, opens the desk |
| `Machine-Reset-Timer` | 1 | Brings failed machines back after their reset time |
| `Simulation-Monitor` | 1 | Waits for all 50 customers, then closes the run and reports |
| `Stop-Request` | 1 (when Stop is pressed) | Runs the stop sequence off the JavaFX thread |

Every log line names the thread that produced it. That makes it possible to check that no thread ever acts on behalf of another customer.

## How the concurrency works

### Customer threads

Each customer is a `Thread` named `Customer-NN-Thread`, running `CustomerTask` (`concurrency/CustomerTask.java`). The customer does all of their own work: queuing, taking a machine, sleeping for the cycle and releasing the machine.

### Resource management: Semaphore + ReentrantLock (`concurrency/MachinePool.java`)

One `MachinePool` class manages each group of machines. It combines two tools because each solves a different problem:

- A **fair `Semaphore`** with one permit per working machine limits how many customers can hold a machine. When all six washers are busy, the seventh customer blocks in `acquire()`. Fairness means machines are handed out in arrival order, so a customer cannot be overtaken forever.
- A **`ReentrantLock`** guards the state of each machine. A permit only says *some* machine is free, not which one. Finding a free washer, marking it BUSY and recording the customer must happen as one atomic step, otherwise two customers could pick the same washer. The lock makes that step atomic, and releasing a machine is atomic the same way.

```java
freeMachines.acquire();          // wait for capacity; no lock is held while waiting
lock.lock();
try {
    Machine machine = firstAvailable();
    machine.status = MachineStatus.BUSY;
    machine.occupant = customer;
    busy++;
    peakBusy = Math.max(peakBusy, busy);
    return machine;
} finally {
    lock.unlock();
}
```

The lock is held only for these few lines of bookkeeping. During the 4-6 second wash the customer sleeps without any lock, which is why several machines visibly run at the same time. A permit is released only *after* its machine is marked AVAILABLE, so a customer holding a permit always finds a free machine. A machine can also only be released by the customer who holds it; any other attempt throws an exception instead of silently corrupting the state.

### Atomic statistics (`service/StatisticsService.java`)

Independent counters such as failures, retries and arrivals are `AtomicInteger`s, because each update is a single read-modify-write. "Customers served" and "total time" are different. The average needs both values from the same moment, and two separate atomics could be read in between one customer's two updates. They are therefore updated and read together under one lock:

```java
public void recordServed(long totalNanos) {
    synchronized (servedLock) {
        served++;
        totalServiceNanos += totalNanos;
    }
}
```

Peak washer and dryer use is updated inside the pool's lock, in the same step that marks a machine busy, so the recorded maximum is the true maximum. It can never exceed 6 or 4, because the semaphore makes that impossible.

Times are measured with `System.nanoTime()`, a monotonic clock, from the moment a customer arrives until their payment succeeds.

### Failures and retries

Each wash has a 5% chance of failing. The failure happens at a random point between 10% and 90% of the cycle, and the wash is not counted. The customer releases the washer straight away rather than holding it while they wait. The washer shows FAILED and stays out of use for a 6 s reset, while the customer waits 3 s and then queues again for any washer.

Each payment has a 5% chance of a kiosk failure. The payment is not counted, and the kiosk is released and resets for 5 s. The customer waits 2 s, as the brief requires, then tries again. A customer counts as served only after a successful payment.

Every machine is released in a `finally` block, so it comes back on every path: success, failure or interruption.

### Deadlock safety

Using the four deadlock conditions from the lectures:

Machines are serially reusable resources, but a customer never holds one machine while waiting for another. The washer is released before the customer queues for a dryer, and the dryer before the kiosk. Without incremental acquisition there is no wait-for cycle, so the run cannot deadlock.

No lock is held while a thread waits on a semaphore or sleeps, which rules out the nested-monitor problem. Failed machines come back through the reset timer even if the run is stopped, so capacity is never lost for good.

### Interrupts and shutdown

`InterruptedException` is never swallowed. A thread that is interrupted while waiting or sleeping restores its interrupt flag, marks the customer as stopped and ends. The `finally` block has already returned any machine. `stop()` interrupts the arrival generator first, so no new customers can appear, then interrupts every other thread, joins them and resets any failed machines. The automated tests and a live check of the running app confirm that no simulation thread is left alive afterwards.

### Start / stop / completion races

The run's phase is an `AtomicReference<Phase>`. `start()` only works with `compareAndSet(READY, RUNNING)`, so a second start throws an exception. Completion and Stop both try `compareAndSet(RUNNING, …)`, and whichever arrives first wins.

### The bonus owner (`concurrency/OwnerTask.java`)

The owner thread waits on a `CountDownLatch`. Each time a customer joins the payment queue, the pool reports the new length. When it reaches 30, an `AtomicBoolean.compareAndSet` makes sure the owner is called exactly once, even if two customers join at the same moment, and the latch opens.

### JavaFX thread rules (`ui/SimulationController.java`)

Simulation threads never touch a JavaFX control. They only:

1. add events to a `ConcurrentLinkedQueue`, and
2. report the end of the run through `Platform.runLater`.

A `Timeline` on the JavaFX thread runs every 100 ms. It empties the queue into the log and reads snapshots of machines (taken under each pool's lock), customers and statistics. Polling at a fixed rate keeps the screen in step with the real state without sending the FX thread hundreds of separate `runLater` calls. The JavaFX thread never sleeps, joins or waits for a machine. Stop runs on its own `Stop-Request` thread because it joins the simulation threads.

## Usability (HCI) decisions

The interface was checked against Nielsen's ten usability heuristics:

| Heuristic | How the interface follows it |
|-----------|------------------------------|
| Visibility of system status | Status chip, simulation clock and "n of 50 served" progress bar; live counts per step in the flow strip; every machine shows its state, user and time left; failures turn red with a countdown. |
| Match with the real world | The screen reads left to right in the order a customer moves (wash, dry, pay, leave), and uses the words of a laundromat (queue, washer, kiosk, left the laundry). |
| User control and freedom | Stop and Reset at any time; tile selection and log filters can be changed freely; Auto-scroll can be switched off to read older lines. |
| Consistency and standards | One colour per meaning everywhere (see Technologies); the same customer codes (C01 to C50) in tiles, queues, journey and exit list. |
| Error prevention | Start is disabled while a run is active; Stop and closing during a run ask for confirmation, with "Keep running" as the default button. |
| Recognition rather than recall | Legend above the customer board and the timeline, labels on every state (never colour alone), tooltips on buttons (with shortcut), flow steps, tiles and machine cards; a machine's full record is one click away instead of having to be remembered. |
| Flexibility and efficiency | Keyboard shortcuts for every main action; one-key export (Ctrl+E) straight into the reports folder with a generated file name. |
| Aesthetic and minimalist design | Neutral base, tints only on the stages, no decorative elements; detail (machine history, journey) appears where it is needed. |
| Help users recover from errors | Export errors are shown in the header with the reason; a stopped run can be reset and started again. |
| Help and documentation | Tooltips, the empty-state hints ("click a tile to follow a customer", "Nobody has left yet"), and this README. |

Text is at least 10 px (most is 12 to 13 px), and text on coloured backgrounds uses the dark shade of the same hue for a contrast ratio of at least 4.5:1.

## Assumptions

The brief leaves these points open. Each choice is a named value in `SimulationConfig`:

1. The first customer also arrives after a random 0-3 s gap.
2. A washer fails at a random point between 10% and 90% of the cycle. The wash restarts from the beginning on a new attempt, with a new random duration.
3. A failed washer is out of use for 6 s while it resets, and the customer waits 3 s before queuing again. They rejoin the back of the queue and get no priority. The brief gives no repair time; these values were chosen so a failure stays visible long enough to notice while watching the run.
4. A failed kiosk is out of use for 5 s while it reboots, and the customer retries after 2 s (from the brief), using the other kiosk if it is free.
5. Dryers do not fail, because the brief only mentions washer and kiosk failures.
6. In the congested scenario, customers keep arriving and washing even though nobody can pay. The owner arrives 3 s after the call and serves payments at a desk that does not fail.
7. "Payment queue" means customers waiting for a payment point, not those already paying.
8. Total time per customer is measured from arrival to successful payment.
9. Breakdown day (extra scenario): one kiosk and one or two washers, chosen at random, break down at random times between 15 s and 45 s. A busy or resetting machine breaks down only when its current cycle or reset ends.

## Testing performed

All results below were produced in this environment (Linux, OpenJDK 21.0.12). Nothing is copied from expected output.

### Automated tests (`./mvnw test`): 25 tests, all passing

The tests run the real simulation code with `timeScale` reduced to 0.05, so a 50-customer run takes a few seconds. `LaundrySimulationTest` also replays each run's event log machine by machine and fails if a machine is ever acquired while someone else holds it, released by the wrong customer, or used while it is resetting.

| # | Test (brief's test list) | Where | Result |
|---|--------------------------|-------|--------|
| 1, 9 | Normal 50-customer run completes; every customer COMPLETED | `normalRunServesEveryCustomerExactlyOnce` | Pass |
| 2, 3, 4 | All 6 washers, all 4 dryers and both kiosks occupied at once | `burstArrivalsSaturateEveryResourceWithoutExceedingCapacity` | Pass (peaks exactly 6 / 4 / 2) |
| 5, 6, 7, 8 | Washer and kiosk failures (30% rate in the test), retries, never counted as success | `failuresAreRetriedAndNeverCountedAsSuccess` | Pass |
| 10 | Statistics consistent (average = mean of each customer's time, at least the minimum possible) | `averageTimeIsComputedFromRealCustomerTimes` | Pass |
| 11 | Second start rejected | `startingTwiceIsRejected` | Pass |
| 12 | Stop leaves no live thread and no occupied machine | `stopReleasesResourcesAndLeavesNoThreads` | Pass |
| 14 | Capacity never exceeded; 24 threads × 300 cycles on a 3-machine pool | `MachinePoolTest` (4 tests) | Pass |
| 15 | No machine occupied after completion | checked in every full run | Pass |
| 16, 17, 18 | Kiosks never used; queue reaches 30; owner called exactly once, before the desk is used | `congestedScenarioCallsOwnerWhenThirtyCustomersQueue` | Pass |
| - | Invalid configuration rejected | `invalidConfigurationIsRejected` | Pass |
| - | Congested run with fewer customers than the call threshold still completes (found in code review) | `smallCongestedRunStillCompletes` | Pass |
| - | Per-machine cycle and failure counts add up to the run totals; every customer's journey visits washer, dryer and payment in order and its failure steps match the log | `machineCountersJourneysAndWaitTimesMatchTheRun` | Pass |
| - | Exported report contains the required statistics, every machine, all 50 customer threads and the full log | `reportContainsRequiredStatisticsEveryMachineAndEveryCustomer` | Pass |
| - | Reports are written into missing folders and named by date, time and scenario | `ReportExporterTest` | Pass |
| - | Idle machine breakdown removes its capacity; a busy machine breaks only after its customer finishes; 16 threads using a pool while two machines break down (no double allocation, no lost permits) | `MachinePoolTest` (3 tests) | Pass |
| - | Breakdown day: planned machines end out of order, everyone is served, and the log replay shows no machine used after it broke down | `breakdownDayTakesPlannedMachinesOutOfOrderAndStillServesEveryone` | Pass |
| - | All-time history adds up across runs, survives reloading, two programs sharing the file keep each other's runs, and a damaged file does not stop the program | `MachineHistoryStoreTest` (3 tests) | Pass |
| - | A breakdown day with one washer and one kiosk breaks neither and still finishes | `breakdownDayAlwaysLeavesAWasherAndAKioskWorking` | Pass |

The whole suite was also run 5 times in a row to look for timing-dependent failures: all 13 tests at that point passed in every run. A 14th test was added after the code review (below).

A code review of the finished source found two bugs, both fixed and retested. A congested run with fewer than 30 customers could never call the owner and hung; the owner is now called at 30 or at the total customer count, whichever is smaller. Stopping the console runner with Ctrl+C or SIGTERM printed a stack trace instead of the report; the report is now printed by the thread that ends the run. Checked with SIGTERM: the report printed and every machine was idle.

A second, broader review of the reorganised code found four more bugs, also fixed. A cycle cut short by Stop was counted as a completed machine cycle (the stop test now compares each machine's completed cycles with the log, and fails without the fix). Console arguments had become case-sensitive and typos were ignored; they are case-insensitive again and unknown ones are rejected. Ctrl+C during the console report could cut the saved file short; the shutdown hook now waits for it. The end of a run waited a fixed 3 s for machine resets; it now waits for the longest (scaled) reset.

A third review, of the breakdown scenario, machine history and timeline, found four more bugs, all fixed. The timeline tab stayed blank when opened after a run. Saving the history overwrote the whole file, which could erase runs saved by the console runner; saves now re-read the file under a file lock and merge (tested with two programs sharing one file). With very few machines a breakdown day could break the last washer or kiosk and never finish; one of each now always survives (tested with one washer and one kiosk). The flow strip counted broken machines as in service.

### Real-time runs (time scale 1.0)

| Run | Duration | Served | Avg time | Max washers | Max dryers | Washer failures | Kiosk failures | Machines idle at end |
|-----|----------|--------|----------|-------------|------------|-----------------|----------------|----------------------|
| Console, normal | 1:36.0 | 50 / 50 | 10.71 s | 6 / 6 | 4 / 4 | 3 | 1 | yes |
| GUI, normal | 1:22.8 | 50 / 50 | 11.3 s | 6 / 6 | 4 / 4 | 3 | 2 | yes |
| GUI, normal (final layout) | 1:32.1 | 50 / 50 | 11.9 s | 6 / 6 | 4 / 4 | 1 | 3 | yes |
| GUI, normal (final design) | 1:14.8 | 50 / 50 | 12.4 s | 6 / 6 | 4 / 4 | 2 | 4 | yes |
| GUI, congested | 2:10.6 | 50 / 50 | 59.0 s | 6 / 6 | 4 / 4 | 2 | 0 (kiosks offline) | yes |

In the congested GUI run, `Customer-30-Thread` called the owner at 00:51.5 when 30 customers were queued. The desk opened at 00:54.5.

### Manual GUI checks

| # | Check | Result |
|---|-------|--------|
| 11 | Pressing Start twice quickly | Only one "Simulation started" event; buttons disabled while running |
| 12 | Stop during a congested run, then inspect the JVM threads (`jcmd <pid> Thread.print`) | 39 customer threads before, **0** simulation threads after; all machines idle |
| 13 | Resizing the window during a run | Window redrew straight away and the clock kept running |
| - | Reset, then a new run | Worked; the second run started cleanly |
| - | Closing the window during a congested run (10 customer threads alive), packaged jar | `stop()` ran from `Application.stop()`, the log showed "resources idle: yes", and the JVM exited 93 ms after the close |
| - | Export report after a completed run | A 52 KB text file was written; its statistics (50 / 50, 12.36 s, 6 / 6, 4 / 4) and machine table matched the screen |
| - | Ctrl+E after a stopped run | `reports/laundry-report-2026-10-05_234937-normal.txt` was created; machines show only the cycles that really finished |
| - | Clicking customer tiles during a run | The journey panel switched customer and kept updating live |
| - | F5 to start, Esc to stop | F5 started a run; Esc opened the Stop confirmation, and Enter (default "Keep running") left the run going |
| - | Closing the window during a run | The confirmation appeared; choosing "Close" stopped all threads ("resources idle: yes") and the process exited |
| - | Packaged jar (`java -jar target/smart-laundry-simulation.jar`) | Starts and runs both scenarios; the screenshots above were taken from it |

## Requirement checklist

**Basic requirements**

| Requirement | Status | Where |
|-------------|--------|-------|
| Each customer is a thread | Done | `LaundrySimulation.generateArrivals`, `CustomerTask` |
| Random arrival every 0-3 s | Done | `LaundrySimulation.generateArrivals` |
| Wait when all 6 washers are busy; wash 4-6 s | Done | `MachinePool.acquire`, `CustomerTask.wash` |
| Wait for one of 4 dryers; dry 3-5 s | Done | `CustomerTask.dry` |
| Pay at one of 2 kiosks; 1-2 s | Done | `CustomerTask.pay` |

**Additional requirements**

| Requirement | Status | Where |
|-------------|--------|-------|
| Synchronized access to washers, dryers, kiosks (Semaphore / ReentrantLock / synchronized) | Done | `MachinePool`, `StatisticsService` |
| 5% washer failure mid-cycle, customer waits and retries | Done | `CustomerTask.useMachine`, `MachinePool.releaseAfterFailure` |
| 5% kiosk failure, retry after 2 s | Done | `CustomerTask.pay` |
| Total served, average time, max concurrent washers and dryers | Done | `StatisticsService`, `MachinePool.peakBusy` |
| Machines visibly operating at the same time | Done | Machine cards and the interleaved event log |
| Simulation runs about 60 s | Partly, see limitations | Runs take about 1.5 min |

**Bonus requirements**

| Requirement | Status | Where |
|-------------|--------|-------|
| Both kiosks down for the day; owner called at 30 queued | Done | `OwnerTask`, congested scenario |
| GUI showing activity in the laundromat | Done | `laundry.ui` |

**Extras (beyond the brief)**

| Feature | Where |
|---------|-------|
| Breakdown day scenario (machines break down for good) | `BreakdownTask`, `MachinePool.breakDown` |
| All-time machine history and machine detail panel | `laundry.history`, `MachineDetails` |
| Machine timeline | `MachineTimeline` |
| Customer journey, exit list, run report export | `JourneyPanel`, `ExitPanel`, `laundry.report` |

## Known limitations

- Run length: the brief asks for about 60 seconds but also for arrivals every 0-3 s. 50 customers at an average gap of 1.5 s take about 75 s just to arrive, so with the required timings a run lasts about 1.5 minutes (about 2 minutes for the congested and breakdown days). This matches the brief's other statement that a run should take 1-2 minutes. The arrival timing was not changed to hit 60 s.
- Waiting room size: the brief gives no limit, so any number of customers can wait.
- Queue order on screen: the queue line lists waiting customers from longest wait to shortest. The fair semaphore serves threads in the order they joined the queue, which is the same order in practice. The display comes from each customer's own state, because the semaphore's internal queue is not readable.
- There is no Pause button. Pausing would need every sleeping customer thread to stop its clock, and the brief does not ask for it, so I left it out rather than add an unsafe version.
- The packaged jar is platform specific (it contains JavaFX native libraries for the build OS).
- The GUI was tested on Linux (X11/XFCE). Windows and macOS were not tested in this environment.

## Troubleshooting

| Problem | Fix |
|---------|-----|
| `./mvnw: Permission denied` | Run `sh mvnw ...`, or `chmod +x mvnw` |
| `JAVA_HOME` not set / wrong Java | Point `JAVA_HOME` at a JDK 21 install; `java -version` must report 21 or later |
| `Error: JavaFX runtime components are missing` | Start the app with `./mvnw javafx:run` or the packaged jar, not by running `LaundryApp` directly with plain `java` |
| `Unsupported JavaFX configuration: classes were loaded from 'unnamed module'` | A harmless warning from running JavaFX on the classpath; the app works normally |
| Window opens with a different font | Inter failed to load; the app logs a warning and uses the system font |
| Dependencies fail to download | Check the internet connection or proxy; Maven needs Maven Central the first time |

## Project structure

```
smart-laundry-simulation/
├── pom.xml                       Maven build (JavaFX, AtlantaFX, JUnit, shade, javafx plugin)
├── mvnw, mvnw.cmd, .mvn/         Maven Wrapper
├── docs/screenshots/             Screenshots of real runs
├── reports/                      Exported run reports (created on first export, not committed)
├── data/                         All-time machine history (created after the first run, not committed)
└── src/
    ├── main/java/laundry/        Packages as listed under Architecture
    ├── main/resources/
    │   ├── styles/app.css        Colours, fonts and layout styling
    │   └── fonts/                Inter, Plus Jakarta Sans, JetBrains Mono (+ OFL licences)
    └── test/java/laundry/        MachinePoolTest, LaundrySimulationTest, ReportExporterTest,
                                  MachineHistoryStoreTest
```
