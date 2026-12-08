---
name: execute
description: Execute a Vision Display plan task by task with subagents, one implementer per task, a reviewer after each, every finding fixed, and a review of the whole change at the end. Use when the owner gives a plan and asks to run it with subagents; that request is the owner's agreement for the subagents of this skill.
---

# Execute

The main session is the controller. Subagents do the work: the controller prepares their inputs, reads their short
answers, decides, keeps the ledger and makes every commit. The controller never edits code: its context is kept for
coordination, and every change gets a review. A subagent never commits.

A request for this skill is a request for its subagents. The approval of a plan is no such request: without it, the
main session runs the plan alone ("Without subagents" of
[docs/agents/workflow.md](../../../docs/agents/workflow.md)).

## The agents

| Agent | Tier | Raised to `strong` | Work |
|---|---|---|---|
| `implementer` | `standard` | for a heavy task; for the new implementer after three fix rounds | implements one task, test first, stages it, writes a report |
| `task-reviewer` | `standard` | for a heavy task | reviews one task from its review package |
| `fix-reviewer` | `fast` | for a heavy task; for a fix round that answers a Critical finding | checks one fix round from its review package |
| `branch-reviewer` | `strong` | | reviews the whole change against the spec |

The three reviewers are read-only: each role states what that forbids.

A task is heavy when one of these lines is true:

- it touches two modules or more, or its diff takes a reviewer more than one pass;
- it needs a design call: a new part of the public API, a change of the `.vf` format, a new thread or executor, a
  new dependency;
- it writes or changes a kernel or a send path (P3 and P14 of
  [docs/agents/performance.md](../../../docs/agents/performance.md));
- it reads an untrusted input, a URL, an image, a GIF, a `.vf` file or a command argument ("What is untrusted" of
  [docs/agents/security.md](../../../docs/agents/security.md)): a parser or a decoder, the URL fetcher or its
  filter, the path check of a command, the process launcher, a permission check.

The tier label of a task is its line `**Tier:**` in the plan. The controller checks the label against the list above
when it dispatches: it raises a `standard` label that the list contradicts, and never lowers a `strong` one.

To dispatch a role:

- Name the role (`implementer`, `task-reviewer`, `fix-reviewer`, `branch-reviewer`) when the runtime registers it.
  Otherwise pass `.agents/skills/execute/roles/<role>.md` as the prompt of the subagent.
- The model of each tier in each runtime is in "The agents and their models" of
  [docs/agents/workflow.md](../../../docs/agents/workflow.md). When the tier of the dispatch is not the tier of the
  agent definition, override the model at the dispatch.
- When the runtime cannot resume a subagent, dispatch a new one with the brief, the constraints, the previous report
  and the findings, verbatim.

## Setup

1. Read the plan once, and the spec it names. A plan or a spec that is not found stops the run: ask the owner.
2. The workspace of the plan is `.orchestration/<plan file name without .md>/`, at the root of the repository. Git
   ignores it. Create it when it is missing. Every command of this skill runs from the root of the repository.
3. When `progress.md` exists in the workspace, the run is resumed: the ledger and `git log` are the memory of the
   run, never what the controller remembers. Start at the first task without a `complete` line and never redo a
   completed task. A task with a `dispatched` line and no `complete` line is taken again at the step where the
   ledger stops; its files are the only changes that step 4 accepts.
4. Check the ground: `git rev-parse --verify HEAD` succeeds, so a base commit exists, and `git status --porcelain`
   prints nothing, so the index and the working tree are clean. Otherwise stop and ask the owner: the review reads
   the index, and a file that someone else staged or left would enter the first task.
5. On a new run, create `progress.md`. Its first line is `# Ledger of the plan <plan path>`, its second line
   `First base: <output of git rev-parse --short HEAD>`.
6. Write `constraints.md` in the workspace: the Global Constraints and the Review Focus of the plan, verbatim, the
   path of the spec, and the rules every agent needs: no `Co-Authored-By` line; a subagent never commits, never
   pushes, never creates a tag; nobody runs a git hook by hand and nobody skips one; temporary files go under
   `~/.cache/vision-display/scratchpad/tmp`, never under `/tmp`.
7. Extract one brief per task: `bash .agents/skills/execute/scripts/task-brief <plan> <task id> <workspace>`. The
   script writes `<workspace>/task-<id>-brief.md`. It fails when the plan has no such task, when a task id is
   written twice or when a code block of the plan never closes: such a failure is a defect of the plan, and a stop.
8. Pre-flight check. Build a table with two kinds of rows: one row per pair of tasks that share a file or an
   interface (do the two tasks agree on its name, its signature and its content?), and one row per task (does the
   task contradict itself, the Global Constraints or the spec?). Decide every conflict, the spec winning over the
   plan. Such a decision, written to the ledger with its reason, is a ruling. Write the table and each ruling to the
   ledger. A conflict that no ruling settles is a stop.

## For each task

1. Record the base, `git rev-parse --short HEAD`, and write `Task <id>: dispatched (base <sha>)` to the ledger.
2. Dispatch an `implementer` with: one line on where the task fits; the path of the brief, which holds the
   requirements of the task and the exact values to use verbatim; the path of the constraints; the interfaces and
   the rulings of earlier tasks that the brief cannot know; the path of the report,
   `<workspace>/task-<id>-report.md`. Never paste the plan nor the history of the earlier tasks.
3. Read the short answer of the implementer and act on its status:

   | Status | When | What the controller does |
   |---|---|---|
   | `DONE` | the task is staged, its tests pass, the report has no concern | goes to step 4 |
   | `DONE_WITH_CONCERNS` | the task is staged and its tests pass; the report names a doubt, or a failure met outside the module of the brief | writes a ruling for each doubt, plans the fix of each failure (see below), then goes to step 4 |
   | `NEEDS_CONTEXT` | the work stopped: a fact or a decision is missing from the brief | gives the fact from the spec, the plan or the ledger and dispatches again; asks the owner when "Working with the owner" of `AGENTS.md` gives the missing decision to the owner |
   | `BLOCKED` | the work stopped: a rule, the brief and the code cannot all be met | writes a ruling when the spec settles the conflict and dispatches again, on the `strong` tier when the conflict is one of design; otherwise stops and asks the owner |

   Never send the same prompt twice. A failure that an implementer meets outside the module of its brief is never
   left: once the task in progress is committed, the controller writes a brief for the failure in the workspace (the
   command that shows it, the module), adds a line to the ledger, dispatches an implementer and runs the review loop
   of this section. The fix is committed as a fixup of the commit of the plan that it changes ("At the end",
   step 4), or as a commit of its own when the failure is older than the first base.
4. The implementer commits nothing: it stages the task. Build the review package of the index:
   `bash .agents/skills/execute/scripts/review-package <base> index <workspace>`. While a file is unstaged or
   untracked, the script writes nothing and prints the names: send them to the implementer, which stages or removes
   each one. The script prints the head, which is here the id of the tree of the index: write that id to the ledger.
   The package leaves out the content of the deleted files, the Gradle lockfiles, the verification metadata, the
   wrapper jar and the binary test files; it lists each added or removed line of a lockfile in a section of its own.
5. Dispatch a `task-reviewer` with the brief, the constraints, the report, the base and the head, the review
   package, the lines of the Review Focus that name this task, and up to four named risks found in the report. Never
   tell a reviewer what not to report.
6. Fix loop. Every finding is fixed, the minor ones included, and no failing test, warning or check is dismissed as
   older than the task or unrelated to it. Send the findings, verbatim, to the same implementer. Then build the
   review package of the fix,
   `bash .agents/skills/execute/scripts/review-package <previous head> index <workspace>`, the previous head being
   the tree id written to the ledger before the round, and dispatch a `fix-reviewer`. Repeat until the verdict is
   Approved: a report that lists no finding of any severity.
   - An "Out of scope" item of a fix reviewer is never dropped: it is a finding of the next round when it is in the
     module of the brief, and a failure outside the module (step 3) otherwise.
   - After three rounds without approval, dispatch a new implementer on the `strong` tier, with the brief, the
     report and the open findings.
   - After five rounds without approval, stop and ask the owner one question per open finding, with options and a
     recommendation. The controller never rules alone to end the loop, and never commits a task whose review is not
     approved.
7. A finding stays unfixed in three cases only: a later task of the plan deletes the code it names; the plan
   mandates that code and the spec agrees; the fix would rewrite pushed history. Each case gets a ruling in the
   ledger, `Ruling: <decision>; <why>; <cost if wrong>`, and reaches the owner in the final report. No finding is
   deferred for its severity. A finding that the owner alone can settle is asked at once, as one question with
   options and a recommendation. A task is approved when its last review is Approved, or when each finding still
   open has its ruling.
8. Once the task is approved, the controller commits the index with the message of the brief. Before the commit,
   check that `git write-tree` prints the id of the approved tree and that `git diff --quiet` succeeds: the working
   tree is then the reviewed index. Run `git commit -m "<message of the brief>"` with no other option: never `-a`,
   never `--no-verify`. When a hook refuses the commit, nothing is committed. A file that a fixer changed is staged
   by the controller and the commit is made again ("Hooks" of
   [docs/agents/build.md](../../../docs/agents/build.md)). Anything else that the hook names goes to the implementer
   as a finding, with a fix round, before the commit is made again. After the commit, `git diff <approved tree> HEAD`
   prints nothing, or only what a fixer changed.
9. Write `Task <id>: complete (commits <base>..<head>)` to the ledger and go to the next task. Never two
   implementers at once: they would share the working tree, the index and the Gradle build.
10. Collect the in-game checks that each report lists: they go to the owner at the end, never as verified.

## Stops

The setup stops the run in two cases: the plan or the spec is not found; the ground check fails. After the setup,
the controller goes from task to task without a report. It decides alone what the spec, the plan and the rules
settle, and writes each decision as a ruling. It stops and asks the owner, in one question with options and a
recommendation, in these cases only:

- a destructive or irreversible action;
- an action outside the repository, other than a write under `~/.cache/vision-display/scratchpad/`;
- a dependency that the spec does not name;
- a choice that "Working with the owner" of `AGENTS.md` gives to the owner and that the spec leaves open;
- a test that cannot be written;
- five fix rounds without approval;
- an incoherent plan: `task-brief` fails, or a task contradicts the spec or another task and no ruling settles it;
- a task that the plan did not foresee and that adds a behaviour the spec does not hold.

A task that the plan did not foresee and that adds no behaviour (a fix too large for one finding, a failure outside
the module of a brief) does not stop the run: the controller writes its brief in the workspace, adds a line to the
ledger and runs the same loop.

## At the end

1. Go through the definition of done of `AGENTS.md`: a point that no task met is met now, through an implementer.
   Then run `./gradlew check`. The controller runs it, never an implementer. A failure is a finding: an implementer
   fixes it and a `fix-reviewer` checks the fix.
2. Build the review package of the whole change,
   `bash .agents/skills/execute/scripts/review-package <first base> HEAD <workspace>`, and dispatch one
   `branch-reviewer` with the spec, the plan, the ledger, the reports of the tasks, the base and the head, and the
   package.
3. Send its findings to one implementer. Every finding is fixed, with a `fix-reviewer` after each round: same
   rounds, same three cases, same rulings as for a task. A fix too large for one finding gets a brief and a review
   of its own.
4. A fix is never a commit of its own on top of the task it corrects. Once its review is approved, commit it with
   `git commit --fixup=<the commit of the task it changes>`, one fixup per commit it changes. The commit-msg hook
   accepts the `fixup!` subjects ("Hooks" of [docs/agents/build.md](../../../docs/agents/build.md)).
5. Fold every fixup: `GIT_SEQUENCE_EDITOR=: git rebase -i --autosquash <first base>`. Check that
   `git diff <head before the fold> HEAD` prints nothing. Then write `Autosquash: <first base>..<new head>` to the
   ledger: the commit ids above that line are the ones before the fold.
6. Run `./gradlew check` again, on the final tree: the report gives the result of that run and of no other. A
   failure goes back to step 3.
7. Report to the owner, in French: the commits after the fold, the result of the last `./gradlew check`, the tests
   run, the rulings, the in-game checks to do, never as verified, and the questions left. Never push and never
   create a tag: the owner does it, or asks for it.
