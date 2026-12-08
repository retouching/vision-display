# Vision Display

Vision Display shows images and videos on a Minecraft server without any client mod: a screen is a wall of maps in
item frames that exist only in packets. The project delivers a public Java API, a plugin for Spigot, Paper, Leaf and
Folia (Minecraft 1.21 to 26.x), a command line that encodes videos, and a file format, the Vision Display Format
(`.vf`). It is a Gradle multi-module build in Java 21, on top of PacketEvents.

This file is the entry point of the rules. It states what applies to every change, gives each numbered rule in a
few lines, and names the page that holds the detail of each part. A rule of a page applies as much as a rule of
this file. When this file and a page disagree, an agent stops and asks the owner: one of the two is wrong.

## What it is for

Three kinds of people use Vision Display:

- the administrator of a server, who installs the jar, creates screens with `/vd` and writes the configuration;
- the developer of a third-party plugin, who compiles against `api` and creates screens and sources from code;
- the player, who watches with a vanilla client and installs nothing.

A screen shows one of five kinds of source: a local image, an animated GIF, an image fetched from a URL and
refreshed, a `.vf` video, or frames that another plugin pushes. The content is the same for every player, or
differs for each player on the same screen. Outside the project, and never added without the owner: sound, a fork
of a server, Bedrock through Geyser, live streams (RTMP, HLS), the engine embedded in the jar of another plugin,
integration and end-to-end tests.

## State of the project

- All seven Gradle modules (`:api`, `:core`, `:media`, `:backends:bukkit`, `:backends:paper`, `:vision-display`,
  `:cli`), `build-logic/`, the standalone example plugin in `examples/`, the pre-commit configuration and the GitHub
  Actions workflows are in place. All Gradle commands of this file are active.
- Lots done: lots 1 through 11 are implemented and verified by unit tests, architecture tests and JMH benchmarks;
  lot 12 local preparation (`examples/`, CI compilation, documentation review) is complete. Pushing `master`, running
  the in-game checks on Spigot, Paper, Leaf and Folia, configuring Maven Central and GitHub Pages, and creating the
  `v0.1.0` tag remain with the owner.
- `docs/usage/`, `docs/api/` and `docs/vf/` are complete and reviewed against
  [docs/agents/writing.md](docs/agents/writing.md).
- A point that a page still lists under "To confirm" is an in-game or post-release check: the owner settles it when
  running a real server or publishing the first release.
- The first release is 0.1.0, delivered by lot 12. While the major version is 0, a minor version may break the API.
  Version 1.0.0 is the decision of the owner alone, once everything works and the owner has approved everything:
  no agent proposes it nor prepares it.

## What is hard

- A map is 128 × 128 pixels, one byte per pixel: an index of the map palette of the game (244 opaque colours and
  transparency in the design; lot 1 checks the palette over the range). Every image is converted to that palette.
- Pixels change through map packets, one rectangle of one map each, sent player by player. A whole frame of a
  4 × 3 screen is 196,608 bytes: about 3.9 MB per second and per viewer at 20 frames per second.
- A server thread has 50 ms per tick for the whole game. A group sends `engine.max-fps` frames per second at most,
  20 in the design, and the update of one frame travels in one bundle, which the client applies in one tick.
- The client drops its entities and its map data at a respawn and at a world change: everything is sent again.
- Folia has no main thread: each region has its own, and a Bukkit object is read on the thread that owns it.
- One jar runs on four servers and on every Minecraft version from 1.21 to 26.x, where packet layouts and entity
  metadata change: packets go through PacketEvents, and the data of a version lives in tables.

## What a mistake costs

| Mistake | Consequence |
|---|---|
| work or a wait on a server thread | the tick slows down for every player of the server, viewer or not |
| a Bukkit object read from another thread than its own | on Folia, an exception or a corrupted state, which no unit test shows |
| a queue, a cache or an image without a limit | the heap of the server fills, then the server stops |
| more bytes than a client can take | the bytes wait in the memory of the server, and the viewer lags |
| a URL that reaches a non-public address | a request inside the network of the hosting company: its internal services, the metadata service of a cloud |
| a real entity, a real map, a write to the world | the world of the administrator keeps the change after the plugin is removed |
| a public signature of `api` that changes | the plugins compiled against the previous release no longer link |
| a `.vf` reader or writer that differs from `docs/vf/` | the files already encoded, and the encoders written from the format, stop working |
| a tag pushed by mistake | a version on Maven Central, which can never be removed |

## When two rules conflict

The first entry of this list wins. When the list does not settle a case, an agent asks the owner.

1. The safety of the server: its tick, its memory, its network.
2. A correct behaviour on the four servers and on the whole range of versions.
3. The compatibility of the API and of the `.vf` format.
4. The measured performance of the kernels.
5. Simplicity, everywhere else.

## Definition of done

A piece of work is done when every point that applies to it is met. Until lot 1 has written the build, no Gradle
command exists: points 1 to 5 start with it.

| The change touches | Points |
|---|---|
| Java code | all |
| the build alone: a Gradle file, the version catalog, a workflow, a hook | 5, 6 and 8; its proof is the command that the plan names, with its expected output |
| documents alone | 6 and 8 |

1. Write the unit test of a behaviour before its code, see it fail, then make it pass
   ([docs/agents/tests.md](docs/agents/tests.md), "Test first"). A test covers a behaviour, never a file, and a
   commit that adds or changes a behaviour holds its unit tests.
2. Until point 5, run the tests of the task only: `./gradlew :<module>:test --tests '<TestClass>'`.
   `./gradlew test`, `./gradlew check` and `./gradlew :<module>:check` wait for that point.
3. A kernel has its benchmark and its allocation test from its first commit; an optimisation gives its numbers
   before and after (P14).
4. A change of `api/` keeps its Javadoc complete: `./gradlew :api:javadoc` passes without a warning, and
   `./gradlew :api:japicmp` passes once a first release exists.
5. At the end of the work, run the whole build once, `./gradlew check`, unless the owner asked for a push and the
   pre-push hook is installed (`.git/hooks/pre-push` exists): the hook then runs it. Under the `execute` skill, the
   controller runs it twice, before the review of the whole change and after the fixups are folded ("Who runs the
   whole build" of [docs/agents/workflow.md](docs/agents/workflow.md)).
6. Fix every finding of a review and every failing test, check or warning met during the work, the minor ones and
   the ones that look older than the change included. A finding stays unfixed only under a ruling, in one of the
   three cases of "Findings, rounds and rulings" in [docs/agents/workflow.md](docs/agents/workflow.md).
7. Every test is a unit test: no Minecraft server, no client, no MockBukkit, no network beyond a loopback HTTP
   server. What a running game alone shows is listed for the owner as an in-game check
   ([docs/agents/tests.md](docs/agents/tests.md), "In-game checks") and is never reported as verified.
8. Update the documents that the change touches ("Documents").

## When a rule cannot be met

An agent stops the work that the rule blocks and reports to the owner: the rule, what prevents it, the options and
a recommendation. A subagent reports the same to the controller, with the status `BLOCKED`. Until the owner
answers, nothing goes around the rule. Never:

- `--no-verify`, `git commit -n`, `SKIP=`, `core.hooksPath`, or any other way to skip or redirect a hook;
- `@Disabled`, a deleted test, a loosened assertion;
- a `@SuppressWarnings` without its reason, an excluded lint, check or Gradle task;
- a workflow, a lockfile or the verification metadata edited to make a check pass;
- a deviation that an agent writes for itself ("Security rules").

## Commands

Module paths: `:api`, `:core`, `:media`, `:backends:bukkit`, `:backends:paper`, `:vision-display`, `:cli`.

- Format: `./gradlew spotlessApply`.
- Compile one module, with Error Prone and NullAway: `./gradlew :<module>:compileJava :<module>:compileTestJava`.
- Tests of one behaviour: `./gradlew :<module>:test --tests '<TestClass>'`. Architecture tests of one module:
  `./gradlew :<module>:test --tests '*ArchitectureTest'`.
- Javadoc of the API: `./gradlew :api:javadoc`. Compatibility with the previous release: `./gradlew :api:japicmp`.
- Jars: `./gradlew :vision-display:shadowJar`, `./gradlew :cli:shadowJar`.
- One benchmark: `./gradlew :<module>:jmh -Pjmh.includes=<Kernel>Benchmark`. The whole build: `./gradlew check`.
- After a change of `gradle/libs.versions.toml`, refresh the lockfiles and the verification metadata, and commit
  them with the change: `./gradlew resolveAndLockAll --write-locks --write-verification-metadata sha256`.

## Before a part is changed

| The change touches | Read first |
|---|---|
| a module, a package, a dependency between modules, a thread, the wiring, a word of the vocabulary | [docs/agents/architecture.md](docs/agents/architecture.md) |
| any Java file | [docs/agents/java.md](docs/agents/java.md) |
| `api/`, an event, anything a third-party plugin calls | [docs/agents/api.md](docs/agents/api.md) |
| a test, a fake, a benchmark | [docs/agents/tests.md](docs/agents/tests.md) |
| a loop over pixels, tiles, frames or viewers, a thread, a queue, a cache, a packet | [docs/agents/performance.md](docs/agents/performance.md) |
| a URL, a file path, a parser, a command, a limit, a dependency | [docs/agents/security.md](docs/agents/security.md) |
| `backends/`, `vision-display/`, Bukkit, Paper, Folia, PacketEvents, `plugin.yml` | [docs/agents/platforms.md](docs/agents/platforms.md) |
| a configuration key, a persisted screen, a command, a message | [docs/agents/platforms.md](docs/agents/platforms.md) ("The settings", "Commands and messages"), [docs/agents/security.md](docs/agents/security.md) ("Limits") |
| the `.vf` format, its reader, its writer, a reference file | `docs/vf/` once lot 9 has written it, the design until then; S9 ([docs/agents/security.md](docs/agents/security.md)), P19 ([docs/agents/performance.md](docs/agents/performance.md)) |
| `cli/`, an argument of the command line, the FFmpeg call | S10 ([docs/agents/security.md](docs/agents/security.md)), [docs/agents/java.md](docs/agents/java.md) |
| a Gradle file, the version catalog, a workflow, a hook, a release | [docs/agents/build.md](docs/agents/build.md) |
| a page of `docs/`, a skill, a role, a Javadoc text, a log line, a text of `messages.yml` | [docs/agents/writing.md](docs/agents/writing.md) |
| a rule, a skill, a role, an agent definition, a spec, a plan, a run of subagents | [docs/agents/workflow.md](docs/agents/workflow.md) |

## Layout rules

- **L1. The modules and their dependencies are fixed.** Each module depends on the entries of its row in the table
  "The dependencies" of [docs/agents/architecture.md](docs/agents/architecture.md) and on nothing else. A new
  entry is the decision of the owner.
- **L2. `core` works on palette indices only.** A frame is indexed, one byte per pixel: colour is converted once,
  when a source is loaded, and the engine is tested with frames written by hand. A palette is a data file of
  `core`. `core` imports neither `java.awt`, `javax.imageio`, `java.net.http`, Bukkit nor PacketEvents.
- **L3. `media` turns images, files and URLs into indexed frames.** Decoding, scaling, colour conversion and
  dithering live there. `media` imports neither Bukkit nor PacketEvents.
- **L4. PacketEvents is called from `backends/` alone, Bukkit from `api`, `backends/` and `vision-display/`.**
  The protocol changes with each Minecraft version, and one module follows it. `api` compiles against Bukkit for
  `Plugin` and the events only. A command imports neither `core`, `media` nor a backend: it calls `api`.
- **L5. Server threads are reached through `TaskScheduler` alone.** No type of `org.bukkit.scheduler` outside
  `BukkitTaskScheduler`, no region scheduler outside `backends/paper`: Folia has no main thread and refuses the
  Bukkit scheduler, and no unit test shows it.
- **L6. No server internals.** No NMS, no CraftBukkit class, no reflection into the server, no Netty handler added
  by the plugin: the internals change at every version. Packets go through PacketEvents.
- **L7. Only `cli` starts a process.** It starts FFmpeg with a list of arguments, never through a shell: encoding
  happens outside the server.
- **L8. The public surface is `party.maigo.visiondisplay.api` and its sub-packages.** Every other package is
  annotated with `@ApiStatus.Internal` in its `package-info.java`.
- **L9. One subject per package, one top-level type per file.** A package name is one lower-case singular word,
  its subject (`palette`, `tile`, `viewer`), never a technical layer (`impl`, `util`, `model`, `manager`).
- **L10. Package-private by default.** A type or a member is `public` only when another package uses it.
- **L11. Wiring is done by hand, in three composition roots.** Constructors receive their collaborators. No
  injection framework, no service locator, and no static mutable state, without exception: static state survives
  a disable. `VisionDisplay.service()` holds nothing and reads the Bukkit `ServicesManager`.
- **L12. An interface exists for one of four reasons.** A boundary between modules (`Transport`, `TaskScheduler`),
  a contract of `api`, two implementations in production, or a boundary with what a unit test cannot run (time,
  the server threads, the network). A fake alone justifies none. No `Impl` suffix, no `I` prefix.
- **L13. Values are records, variants are sealed.** An immutable value is a `record`, and no record holds an
  array. A type of `api` that may gain a setting or a measure is a `final` class with a builder or accessors. A
  closed set of variants is a `sealed interface` read with an exhaustive `switch`, without a `default` branch.
- **L14. `docs/vf/` is the authority on the `.vf` format.** The reader and the writer live in `core`. A change of
  one byte of the format changes `docs/vf/`, the reference files and their tests in the same commit.
- **L15. The settings are read at enable and at `/vd reload`.** The plugin turns its files into immutable records
  and hands them to the modules. `core` and `media` read no configuration file.
- **L16. Data that changes with the Minecraft version lives in `backends/bukkit`.** One table per subject, in the
  package `version`, with its unit test, read with `floorEntry`: a newer version takes the last entry.

## Code rules

They apply everywhere, the tests included. [docs/agents/java.md](docs/agents/java.md) holds each rule in full with
its models, and the six deviations that Bukkit forces ("What the platform imposes"). The test or the tool that
checks each layout rule and each code rule is in "The rules and what holds them" of
[docs/agents/architecture.md](docs/agents/architecture.md).

- Java 21: JDK 25 compiles with `--release 21`, and the tests run on Java 21 and on Java 25. No preview feature, no
  incubator module, no `--add-opens`, no `--add-exports`.
- A class is `final`. A field is `private`, and `final` unless it is the mutable state of its owner class, whose
  Javadoc says how the field is guarded: `volatile`, a lock (`@GuardedBy`) or one thread.
- No `synchronized`, anywhere: a lock is a `ReentrantLock`. A collection handed out is a snapshot (`List.copyOf`).
- Every package is `@NullMarked`. A public method returns an `Optional` or an empty collection, never `null`; a
  non-public method may return `@Nullable`. `@SuppressWarnings("NullAway")` is never written.
- `var` only when the type is written on the same line, never for a number. No raw type.
- A domain failure is an unchecked exception that derives from `VisionDisplayException`; a misuse is
  `IllegalArgumentException`, `IllegalStateException` or `NullPointerException`. No checked exception crosses a
  module boundary, and nothing is swallowed: "Where an exception ends" lists the places that catch.
- Time for scheduling is the injected `Ticker`, a date is an injected `InstantSource`, a file is `java.nio.file`.
  "Allowed and forbidden APIs" lists what is never called, among which `java.io.File`, `Date`, `Instant.now()`,
  `Thread.sleep`, `ThreadLocal`, Java serialization, `System.out` and `System.exit` outside `cli`, and reflection
  apart from the two lookups of a class by name that the bootstrap makes.
- An executor and the `HttpClient` are stopped with `shutdownNow()` and a bounded wait, never with `close()`
  ("Stopping an executor"). No `join()` nor `get()` without a timeout.
- An acronym in a name is written as a word: `UrlSource`, `VfReader`. No `Impl` suffix, no `I` nor `Abstract`
  prefix, no name that ends in `Utils`, `Helper`, `Manager` or `Data`. An accessor has no `get` prefix
  (`screen.id()`); a boolean reads `isX()` or `hasX()`.
- A bound that the administrator may change is a limit, a setting of `config.yml`. A value that may be tuned, that
  is built once or that two places read is a `private static final` constant in the class of its concept. Any
  other value stays inline. A text that a player reads lives in `messages.yml`.
- Every public and protected type and member has a Javadoc, in every module. No `//` comment, except one that
  states a reason the code cannot express; never a commented-out line, a `TODO` or a `FIXME`.
- A log line goes through the injected `System.Logger`; nothing is logged per frame, per packet or per viewer.
- Blank lines separate the steps of a method body ("Blank lines"); Spotless owns the rest of the format.

## Performance and load rules

A summary, with the identifiers and the titles of [docs/agents/performance.md](docs/agents/performance.md). The
page holds each rule in full, its reason, its code model, the budgets and the measures.

- **P1. Never block a server thread.** No I/O, no decoding, no `join()` nor `get()` on a future.
- **P2. Never touch Bukkit state from another thread than its own.** Data crosses threads as immutable snapshots.
- **P3. A hot path has an allocation budget.** 0 bytes per call in a kernel; a bound per frame and per send.
- **P4. Every queue, buffer and cache has a limit.** A late viewer receives the current canvas, never a backlog.
- **P5. Never write to a viewer that cannot take it.** Writable first, then the byte budget; the rest stays dirty.
- **P6. One group, one thread at a time.** No lock is held during a send, an I/O or a call into another plugin.
- **P7. Virtual threads carry blocking I/O only.** CPU work runs on the media pool or on the video pool.
- **P8. Every blocking call has a timeout.** Every thread and executor is named, and stopped at disable.
- **P9. Decode once and share.** One download, one decoding and one conversion per resolved source.
- **P10. Validate a size before allocating for it.** Exact arithmetic, then the limit, then the buffer.
- **P11. A screen without a viewer decodes nothing, downloads nothing and sends nothing.**
- **P12. One bundle per viewer and frame.** A bundle is closed at `MAX_BUNDLE_PACKETS`.
- **P13. Time comes from the ticker.** Scheduling never reads the wall clock.
- **P14. A kernel ships with its benchmark, an optimisation with its numbers.**
- **P15. A pulled provider never works on the broadcast thread.** The video pool reads and inflates ahead.
- **P16. A whole frame is compared before it is sent.** Only the tiles that differ are marked.
- **P17. An animation in memory is stored as deltas.**
- **P18. The media pool yields to the game.** Its threads and its queue are bounded; a full queue refuses the load.
- **P19. A `.vf` file is read in bounded memory.** The memory of an open video never depends on its length.
- **P20. A player who quits leaves no state behind.**
- **P21. A late result is dropped.** Each change of source and each refresh takes a generation number.

## Security rules

A summary, with the identifiers and the titles of [docs/agents/security.md](docs/agents/security.md). Untrusted: a
URL, a DNS answer, the response of a URL, an image, a GIF, a `.vf` file, a command argument, a template variable,
a video given to the command line. A deviation from an S rule or from a P rule needs the agreement of the owner
first, and is then written in "Deviations" of the same page.

- **S1. Only `http` and `https` are fetched.** A URL with user information is refused.
- **S2. A non-public address is refused before every request.** Every address of the host is checked.
- **S3. Redirects are followed by hand.** Each hop goes through S1, S2 and S16; `https` to `http` is refused.
- **S4. A download is bounded in bytes and in time.**
- **S5. The type is read from the bytes.** `Content-Type` and the extension are ignored.
- **S6. Dimensions are checked before any pixel is decoded.**
- **S7. A player never chooses where the server connects.** An administrator or a plugin writes a URL template.
- **S8. Commands read files inside `media/` only.**
- **S9. A parser checks every value it reads.** Sizes and offsets are combined with exact arithmetic.
- **S10. Only `cli` starts a process.** `ProcessBuilder` receives a list of arguments, without a shell.
- **S11. The query string of a URL is never shown.** Neither in a log, a message, an exception nor a `toString()`.
- **S12. Every command checks its permission.**
- **S13. No code is downloaded or loaded at run time.** Every dependency is in the catalog, shaded and relocated.
- **S14. A new dependency is the owner's call.**
- **S15. Every limit is a setting with a default and a ceiling.** No value of a setting turns a limit off.
- **S16. A host list is exact and is checked at every hop.**
- **S17. Decoded content has a budget in bytes.**
- **S18. No switch turns a check off.** No setting, system property, environment variable, setter nor test mode.
- **S19. A value from outside loses its control characters before it enters a log line.**

## Documents

- `docs/agents/` holds the pages that this file names. [docs/agents/writing.md](docs/agents/writing.md) holds the
  tone of every document, this file included, and the rules of the pages written for people.
- `docs/usage/` for the administrator, `docs/api/` for the developer of a third-party plugin and `docs/vf/` for
  the author of an encoder will arrive with their lots; no page is created empty. A page for people changes in the
  commit of the change it describes, names nothing internal, and never links to `AGENTS.md` nor to `docs/agents/`.
- The design, `~/.cache/vision-display/scratchpad/specs/2026-12-08-vision-display.md`, and the roadmap,
  `ROADMAP.md` at the root of the working copy, are never committed. An agent that does not find one of them stops
  and asks the owner. An agent writes in `ROADMAP.md` only with the agreement of the owner.
- No `README.md` exists: none is created until the owner asks.

## Git

- `origin` is the forge of the owner, `git.oh.rip/sylvain/vision-display`, mirrored to GitHub, where the workflows
  run. The default branch is `master`.
- Conventional Commits, small and focused, in English, with the types `feat`, `fix`, `refactor`, `test`, `docs`,
  `build` and `chore`. A breaking change takes `!` after its type, without a `BREAKING CHANGE:` footer. No
  `Co-Authored-By` line.
- Commit on the current branch, `master` included. A branch is created only when the owner asks.
- A push or a tag needs a request of the owner for that push or that tag: an earlier agreement does not carry
  over. A `v*` tag publishes a release.
- A push that must not start the CI has `[skip ci]` in an empty commit of its own, the last one, never in the
  message of a commit that changes files.
- The main session makes every commit; a subagent never commits.
- A commit holds a finished change, with every fix of its review; no commit is made earlier to save a state of the
  work. Under the `execute` skill, a task is finished when its review is approved. Without subagents, a task is
  finished when the main session has read its diff against the brief and the definition of done is met.
- While the commit of a subject is not pushed, a later fix, a change of design or a new request of the owner on
  that subject goes into that commit, never on top of it: `git commit --fixup=<commit>`, then
  `GIT_SEQUENCE_EDITOR=: git rebase -i --autosquash <base>` before the report. The release notes are written from
  the commits, and a fix stacked on the commit it corrects would appear there as a change of its own.
- A line of `AGENTS.md` or of a page that describes a change goes into the commit of that change.
- Never commit `.env`, a token, a signing key, `CLAUDE.local.md` or a cache.

## Working with the owner

- Build only what the owner asks: nothing that a player, an administrator or a developer can observe is added
  unless the design or an approved spec holds it.
- The owner decides: the scope of a change; a new dependency between modules; a new dependency; a public element
  of `api`; a byte of the `.vf` format; a command, a configuration key, a message; a limit and its value; a
  deviation from a rule; a push; a tag; a write in `ROADMAP.md`; version 1.0.0. An agent decides the rest alone
  (the body of a method, a non-public name, the shape of a test) and says so in its report.
- A choice of that list is asked as one question, with options and a recommendation, as soon as it appears; the
  work that depends on it waits. An agent stops and asks the same way for a test that cannot be written, a
  destructive or irreversible action, a dependency that the spec does not name, and the other cases of "The stops"
  in [docs/agents/workflow.md](docs/agents/workflow.md).
- Every code change (a bug fix, a small change, a feature) goes through the cycle sketch, plan, execute, with the
  skills of `.agents/skills/` ([docs/agents/workflow.md](docs/agents/workflow.md)). No code is edited from a
  problem report, an audit or a discussion without an approved spec and an approved plan, unless the owner asks to
  bypass the cycle.
- A change of documents alone is outside the cycle: the owner reads its diff. A change of `docs/vf/` changes the
  format and goes through the cycle ("Outside the cycle" of [docs/agents/workflow.md](docs/agents/workflow.md)).
- Before the main session dispatches a subagent, it asks the owner: which subagents, for what, and why the main
  session should not do the work itself. A request for `execute` is a request for its subagents; the approval of a
  plan is no such request. Without that agreement, the main session runs the plan itself, task by task: the test
  first, its own diff read against the brief, one commit per task ("Without subagents" of
  [docs/agents/workflow.md](docs/agents/workflow.md)).
- A spec gets one plan, which covers the whole spec, and one plan exists at a time. Each lot of `ROADMAP.md` gets
  its own spec and its own plan, which never contradict the design without the owner.
- The documents of the repository, the code and the commits are in English. The specs, the plans, `ROADMAP.md`,
  and the questions and reports to the owner are in French. The specs and the plans live outside the repository,
  in `~/.cache/vision-display/scratchpad/specs/` and `~/.cache/vision-display/scratchpad/plans/`.
- Temporary files go under `~/.cache/vision-display/scratchpad/tmp`, never under `/tmp`, which is held in memory
  on the machine of the owner.

## Hooks

Git runs the hooks through `pre-commit`: the Conventional Commits check at commit-msg, `./gradlew spotlessCheck`
and the fixers at pre-commit, `./gradlew check` at pre-push. Lot 1 writes their configuration ("Hooks" of
[docs/agents/build.md](docs/agents/build.md)). Nobody runs a hook by hand (`pre-commit run`) and nobody skips one.

Under Claude Code, `.claude/settings.json` runs `.claude/hooks/guard-bash.sh`, which needs `jq`. It refuses a hook
run by hand, a way around the hooks (`--no-verify`, `git commit -n`, `SKIP=`, `core.hooksPath`) and, in a subagent,
a git command that commits, pushes, tags or moves HEAD. Codex and Antigravity have no such guard ("The hooks and the
guard" of [docs/agents/workflow.md](docs/agents/workflow.md)).
