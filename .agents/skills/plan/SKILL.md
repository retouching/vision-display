---
name: plan
description: Turn an approved Vision Display spec into an implementation plan of small tasks, each with its files, interfaces, tests and commit message, that the execute skill or the main session can run. Use after the sketch skill, or when the owner asks for a plan.
---

# Plan

The plan splits the spec into tasks that an agent with no other context can do alone. The spec stays the authority:
the plan never adds a behaviour that the spec does not hold, and when the plan and the spec disagree, the spec wins.

One spec, one plan: the plan covers the whole spec, never a part of it, whatever its length. One plan at a time: no
plan is written while another one waits for its execution.

## 1. Before writing

- Read the spec, `AGENTS.md` and the pages of `docs/agents/` for every part that the spec touches.
- Read the code that each task will change, as far as needed to name its files and its line ranges.
- Ask the owner about every choice that "Working with the owner" of `AGENTS.md` gives to the owner and that the
  spec leaves open, one question per message, the recommended option first: the plan settles none of them alone.

## 2. Write the plan

Write the plan in French, in `~/.cache/vision-display/scratchpad/plans/<YYYY-MM-DD>-<subject>.md`, never in the
repository. The headings `### Task <id>:`, `## Global Constraints` and `## Review Focus` and the bold labels stay in
English: the execute skill finds them by name. Every text that a task copies into the repository (a name, a
Javadoc, a message, a commit message) is written in English in the plan. Layout:

```markdown
# <Title> : plan d'implémentation

**Goal:** one sentence.
**Architecture:** the order of the tasks and why.
**Spec:** <absolute path of the spec>

## Global Constraints
<the exact values and rules that every task follows: names, packages, sizes, limits, formats, messages>

## Review Focus
<the risky points, each with its task and the test that covers it; every hot path that the plan touches, with its
level (kernel, frame, send) and its benchmark; every untrusted input that the plan touches, with its rule>

---

### Task 1: <title>

**Tier:** standard | strong
**Commit:** `<conventional commit message>`

**Files:**
- Create / Modify / Delete / Test: <paths, with line ranges when they help>

**Rules:**
- <the rules that apply, by identifier (`L4`, `P3`, `S9`), and the sections that apply of the pages without
  identifiers>

**Interfaces:**
- Consumes: <what an earlier task produced>
- Produces: <the signatures that a later task uses>

**Benchmarks:**
- <the JMH benchmark that the task adds or runs again, its parameters and the number it must keep; `none` when the
  task touches no kernel>

- [ ] **Step 1:** the unit tests, in code when the shape matters
- [ ] **Step 2:** run the tests of the task (`./gradlew :<module>:test --tests '<TestClass>'`): they fail
- [ ] **Step 3:** implement
- [ ] **Step 4:** run the tests of the task only, then `./gradlew spotlessApply`,
      `./gradlew :<module>:compileJava :<module>:compileTestJava` and the `*ArchitectureTest` of the module: they
      pass (plus `./gradlew :api:javadoc` when the task touches `api/`)
- [ ] **Step 5:** stage the files of the task by name (`git add <paths>`) and write the report
```

Rules for the tasks:

- One task, one commit. A task is small enough for one agent: one module, one behaviour, a diff that a reviewer
  reads in one pass. A task that cannot compile alone joins the task it depends on: the build fails on a warning, so
  a half-wired class does not pass.
- A task delivers a behaviour someone can use: its types, its logic and its tests, together. A lone record, an enum,
  an interface without its first implementation or a test file apart from its code is never a task: it joins the
  task of the behaviour it serves. One long task that a single agent can still review is better than two tasks that
  deliver half a behaviour each.
- A task stays inside the module boundaries of `docs/agents/architecture.md`. A behaviour that crosses modules is
  cut along them, in dependency order (`api`, then `core`, then `media` or the backends, then the plugin or the
  `cli`), each task producing the interface that the next one consumes.
- `**Tier:**` is the tier label of the task: `strong` for a heavy task, `standard` otherwise. The list that makes a
  task heavy is in "The agents" of the execute skill.
- `**Commit:**` is the Conventional Commits message with which the controller commits the task, once its review is
  approved. No step of a task commits, pushes or creates a tag.
- Each task names, by identifier, the rules that apply to it: `L1` to `L16` of `AGENTS.md`, the `P` rules of
  `docs/agents/performance.md`, the `S` rules of `docs/agents/security.md`. For the pages without identifiers
  (`architecture.md`, `java.md`, `api.md`, `platforms.md`, `tests.md`, `build.md`, `writing.md`), it names the
  sections that apply.
- Each task names its tests by file and by test name, and gives the code of the tests whose shape matters. Every
  test is a unit test (`docs/agents/tests.md`): never plan a server, a client, MockBukkit or a real network call.
- A task without a behaviour (a Gradle file, a workflow, a hook, a document, a measure, the check of an assumption)
  replaces steps 1 and 2 by its proof: the command that must pass with its expected output (`./gradlew check` on the
  empty project), or the evidence to record (the source read, the numbers, the machine, the date). No unit test is
  written for the form.
- What needs a running game belongs to the owner: the task writes how to measure or what to look at, and leaves the
  result as an in-game check.
- A task that adds or changes a kernel names its benchmark under `**Benchmarks:**`, and the Review Focus lists every
  hot path that the plan touches, with its level (kernel, frame, send) and its benchmark.
- A task that adds a public element of `api/` gives its signature and its Javadoc contract verbatim from the spec.
- A task that changes one byte of the `.vf` format changes `docs/vf/`, the reference files and their tests in the
  same commit.
- A task that needs a new library names it with the version and the decision of the owner that the spec holds, and
  lists the version catalog, the lockfiles and `gradle/verification-metadata.xml` among its files.
- In `### Task <id>:`, the id is made of letters and digits, with single dots or hyphens inside (`1`, `3.1`,
  `4-b`), and is written once in the plan. The script `task-brief` ends a task at the next heading of level 1 to 3
  and at a line `---`, outside a code block. So, inside a task, a heading has four `#` or more and no line is `---`
  alone; a code block that holds another one opens with a longer fence; a section after the last task, such as an
  annex, starts with a heading of level 1 to 3.
- The last task updates the documents that the change touches and "State of the project" of `AGENTS.md`, and writes
  the list of in-game checks for the owner. It does not run `./gradlew check`: the controller runs it, once before
  the review of the whole change and once after the fixups are folded. A main session that runs the plan alone runs
  it once, at the end.

## 3. Check the plan

Before showing the plan, read it once as the implementer of each task would. Every task gives its files, its tests
or its proof, its tier label and its commit message. Each interface that a task consumes comes from an earlier task.
No task contradicts the Global Constraints. Fix what fails.

Then show the owner the path of the plan, ask for approval, and ask for the execution mode when the owner has not
given it. The execution mode is one of two: with subagents, through the execute skill, or by the main session alone,
task by task ("Without subagents" of [docs/agents/workflow.md](../../../docs/agents/workflow.md)). The approval of
the plan is not a request for the execute skill.
