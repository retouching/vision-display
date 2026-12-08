# Workflow: sketch, plan, execution

Every code change (a bug fix, a small change, a feature) goes through three steps, each with its skill in
`.agents/skills/`: the sketch, the plan, the execution. The owner approves the output of each step before the next
one starts. The skills hold the steps in detail; this page holds what the three share, and the reasons.

| Step | Skill | Output | Who decides |
|---|---|---|---|
| Sketch | `sketch` | a spec, in French, in `~/.cache/vision-display/scratchpad/specs/` | the owner, one question at a time |
| Plan | `plan` | one plan of small tasks, in French, in `~/.cache/vision-display/scratchpad/plans/` | the owner approves the plan and gives the execution mode |
| Execution | `execute`, or the main session alone | one commit per task on the current branch | the controller, by rulings, inside what the spec, the plan and the rules settle |

## The words

| Word | Meaning |
|---|---|
| controller | the main session while it runs the `execute` skill: it prepares the inputs of the subagents, decides, keeps the ledger and makes every commit |
| implementer, task reviewer, fix reviewer, branch reviewer | the four subagents of the `execute` skill; their roles are in `.agents/skills/execute/roles/` |
| execution mode | how a plan is run: with subagents, through the `execute` skill, or by the main session alone. The owner gives it when the plan is approved |
| brief | the text of one task, extracted from the plan by the script `task-brief`: the requirements of the implementer |
| review package | the file that the script `review-package` writes for a reviewer: the stat, the changes of the dependencies and the diff |
| ledger | `progress.md`, in the workspace `.orchestration/<plan>/`: the memory of a run |
| finding | a defect that a reviewer reports, with its severity: Critical, Important or Minor |
| concern | a doubt that an implementer reports |
| fix round | one pass of the implementer over the findings of a review, followed by a fix review |
| approved | the verdict of a review that lists no finding of any severity |
| ruling | a decision of the controller, written to the ledger with its reason and its cost if it is wrong |
| tier | the strength of the model of a subagent: `fast`, `standard` or `strong` |
| tier label | the line `**Tier:** standard` or `**Tier:** strong` of a task in the plan |
| heavy task | a task that runs on the `strong` tier; the list that makes a task heavy is in "The agents" of the `execute` skill |

## Outside the cycle

- An answer to a question, an audit or a review that changes no file.
- A change of documents alone: a page of `docs/agents/`, `AGENTS.md`, a skill, a role, an agent definition. The main
  session makes it, the owner reads its diff, and that reading is its review: the commit follows the approval of
  the owner.
- A change of `ROADMAP.md`, which needs the agreement of the owner and is never committed.

A change of `docs/vf/` is no change of documents alone: it changes the format, and goes through the cycle
([writing.md](writing.md)).

When the owner asks to bypass the cycle for a code change, the definition of done of [AGENTS.md](../../AGENTS.md)
still applies and the reading of the diff by the owner is the review.

## Where the files go

| File | Place | Reason |
|---|---|---|
| specs and plans | `~/.cache/vision-display/scratchpad/specs/` and `plans/`, never in the repository | a spec and a plan describe one piece of work and go stale when it is finished; the repository keeps only what stays true |
| the ledger, the briefs, the reports, the review packages | `.orchestration/<plan file name without .md>/`, which git ignores | they serve one run |
| temporary files | `~/.cache/vision-display/scratchpad/tmp` | `/tmp` is held in memory on the machine of the owner |

A text that a spec or a plan copies into the repository (a name, a Javadoc, a message, a commit message) is written
in English there; the rest of a spec and of a plan is in French, as are the questions and the reports to the owner.

## The design and the roadmap

The design of the whole project is one document,
`~/.cache/vision-display/scratchpad/specs/2026-12-08-vision-display.md`: the scope, the modules, the sketch of the
API, the `.vf` format, the milestones. One plan cannot cover it.

`ROADMAP.md`, at the root and never committed, cuts the design into lots, in order. Each lot goes through the three
steps on its own: one spec, one plan, one execution. The sketch of a lot starts from the design, asks the owner only
what the design leaves open, and never contradicts the design without the agreement of the owner. An agent that
does not find the design or the roadmap stops and asks the owner.

The first release is 0.1.0, delivered by lot 12. Version 1.0.0 is the decision of the owner alone: no spec, no plan
and no agent proposes it.

## The sketch

The request becomes a spec: the intention, the objectives, what is out of scope and what the change must never
cause, what stays, goes and arrives, the errors, the load, the data and the formats, the dependencies, the in-game
checks, the documents to update.

- The agent asks one question per message, with the recommended option first.
- The owner settles every choice that "Working with the owner" of [AGENTS.md](../../AGENTS.md) gives to the owner.
  The value of a limit is decided at the sketch, with what it represents in memory or in throughput. The version of
  a new library is looked up at the sketch, written in the spec and approved with it.
- Each point of the spec is marked `[validé]` once the owner has decided it and `[proposé]` while it waits for the
  owner. The sketch ends when no `[proposé]` point is left and the owner approves the spec.

## The plan

The spec becomes one plan, which covers the whole spec: a spec is never split into several plans, and no plan is
written while another one waits for its execution. The spec stays the authority: when the plan and the spec
disagree, the spec wins.

- A task is small enough for one agent: one module, one behaviour, a diff that a reviewer reads in one pass. One
  task makes one commit.
- A task names its tier label, its commit message, its files, the rules that apply by identifier (`L4`, `P3`,
  `S9`), the interfaces it consumes and produces, its benchmarks and its tests by name.
- A task without a behaviour (a Gradle file, a workflow, a hook, a document, a measure, the check of an assumption)
  names the proof that replaces its test: a command with its expected output, or the evidence to record
  ([tests.md](tests.md), "Test first"). Most tasks of lot 1 are of that kind.
- The plan opens with its Global Constraints, the exact values that every task follows, and its Review Focus, the
  risky points with the tests that cover them. The task reviewer receives the lines of the Review Focus that name
  its task.
- The last task updates the documents and writes the list of in-game checks. No task runs `./gradlew check`.
- The approval of a plan is not a request for the `execute` skill: the plan skill asks the owner for the execution
  mode.

## The execution

### With subagents

A request for the `execute` skill is a request for its subagents. The main session is then the controller and never
edits code. For each task, in the order of the plan, the controller:

1. extracts the brief of the task from the plan;
2. dispatches an implementer, which writes the test first, implements, stages its files without a commit and writes
   a report;
3. builds the review package of the index and dispatches a task reviewer, which answers two questions: does the
   change match its brief, and is it well built;
4. sends every finding back to the implementer, the minor ones included, then dispatches a fix reviewer on the fix,
   until the review is approved;
5. commits the task, once, with the message of the brief;
6. writes the task as complete in the ledger.

Before the first task, the controller checks that a base commit exists and that the index and the working tree are
clean. After the last task, it runs `./gradlew check`, dispatches a branch reviewer on the whole change, has every
finding fixed, folds the fixes into the commits they change, runs `./gradlew check` again on the final tree, and
reports to the owner in French.

After a lost context, the controller resumes from the ledger and from `git log`, never from what it remembers.

### Without subagents

Without a request for the `execute` skill, the main session runs the plan itself, task by task:

1. it reads the task of the plan as its brief;
2. it writes the test first, or runs the proof of the task, then implements;
3. it runs the steps of "Before each report" of the implementer role and stages the files of the task;
4. it reads its own staged diff against the brief and against the lists of the task reviewer role, and fixes what it
   finds;
5. it commits: one commit per task, with the message of the plan.

At the end, the main session goes through the definition of done of [AGENTS.md](../../AGENTS.md), runs
`./gradlew check` once, as its point 5 says, and reports to the owner in French with the list of in-game checks. The
stops and the three cases of an unfixed finding are the same as with subagents.

### Who commits, and when

- The main session makes every commit. A subagent never commits, never pushes, never creates a tag.
- A commit holds a finished task: with subagents, its review is approved; without them, the main session has read
  its diff against the brief. No commit is made earlier to save a state of the work.
- A later fix (the review of the whole change, a decision of the owner) goes into the commit it changes, as a fixup
  folded before the report, as long as that commit is not pushed. The release notes are written from the commits,
  and a fix stacked on the commit it corrects would appear there as a change of its own.
- No run pushes and no run creates a tag: the owner does it, or asks for that push or that tag.

### Who runs the whole build

During a task, the only test command is `./gradlew :<module>:test --tests '<TestClass>'`. With subagents, the
controller runs `./gradlew check`, never an implementer: once before the review of the whole change, once after the
fixups are folded. The report gives the result of the last run. Without subagents, the main session runs it once, at
the end.

## Findings, rounds and rulings

Every finding is fixed, the minor ones included. A failing test, a warning or a check failure is never dismissed as
older than the change or unrelated to it.

- A finding stays unfixed in three cases only: a later task of the plan deletes the code it names; the plan mandates
  that code and the spec agrees; the fix would rewrite pushed history. Each case gets a ruling in the ledger and
  reaches the owner in the final report. No finding is deferred for its severity.
- After three fix rounds without approval, the controller dispatches a new implementer on the `strong` tier.
- After five, the controller stops and asks the owner one question per open finding. It never rules alone to end
  the loop and never commits a task whose review is not approved.
- A failure that an implementer meets outside the module of its brief is not fixed in that task: the implementer
  reports it with the status `DONE_WITH_CONCERNS`, and the controller dispatches its fix. Nothing is left.
- A deviation that a diff adds to "Deviations" of [security.md](security.md) is a Critical finding unless the brief
  quotes the agreement of the owner. A switch that turns a check off is Critical (S18, [security.md](security.md)).

The task reviewer checks the rules that the pages give to review: the rows marked `review` in "The rules and what
holds them" of [architecture.md](architecture.md) and in "What holds these rules" of [java.md](java.md),
[performance.md](performance.md), [security.md](security.md), [tests.md](tests.md), [build.md](build.md) and
[writing.md](writing.md). The branch reviewer checks what shows across tasks only, the lifecycle of
[platforms.md](platforms.md) included: everything that the enabling starts is stopped at disable, also when a step
of the enabling fails.

## The stops

Between two tasks the controller goes on without a report. It stops and asks the owner, in one question with
options and a recommendation, in these cases only:

- a destructive or irreversible action;
- an action outside the repository, other than a write under `~/.cache/vision-display/scratchpad/`;
- a dependency that the spec does not name;
- a choice that "Working with the owner" of [AGENTS.md](../../AGENTS.md) gives to the owner and that the spec
  leaves open;
- a test that cannot be written;
- five fix rounds without approval;
- an incoherent plan: `task-brief` fails, or a task contradicts the spec or another task and no ruling settles it;
- a task that the plan did not foresee and that adds a behaviour the spec does not hold.

The setup stops the run earlier in two cases: the plan or the spec is not found; no base commit exists, or the index
or the working tree is not clean. A main session that runs a plan alone stops in the same cases.

## The agents and their models

| Agent | Tier | Claude Code (`.claude/agents/`) | Codex (`.codex/agents/`) | Antigravity (`.antigravity/agents/`) |
|---|---|---|---|---|
| `implementer` | `standard` | `sonnet` | `model_reasoning_effort = "medium"` | `inherit` |
| `task-reviewer` | `standard` | `sonnet` | `model_reasoning_effort = "medium"` | `inherit` |
| `fix-reviewer` | `fast` | `haiku` | `model_reasoning_effort = "low"` | `flash` |
| `branch-reviewer` | `strong` | `opus` | `model_reasoning_effort = "high"` | `pro` |

- The `strong` tier is `opus` in Claude Code, `model_reasoning_effort = "high"` in Codex and `pro` in Antigravity.
  The controller overrides the model of the agent definition at the dispatch for a heavy task, for the new
  implementer after three fix rounds, and for the fix review of a Critical finding.
- The implementer implements one task, test first, stages it and writes a report. The task reviewer reviews one task
  from its review package. The fix reviewer checks that a fix round addressed each finding. The branch reviewer
  reviews the whole change against the spec.
- The text of a role lives once, in `.agents/skills/execute/roles/<role>.md`. Each runtime has one definition per
  agent in its own folder, which holds the name, the description, the model and the tools, and sends the agent to
  its role file. `.agents/agents.json` registers the folder of Antigravity. A runtime without agent definitions
  passes the role file as the prompt of the subagent and maps the tier to its own models.
- The three reviewers are read-only. No runtime enforces it: a reviewer has a shell. The rule is held by the role,
  by the tool list of the agent definition where the runtime has one (no edit tool for a reviewer in Claude Code
  and in Antigravity; Codex has no such list), and by the check of the controller before each commit: the tree of
  the index is the approved tree, and the working tree is that index.

## The hooks and the guard

Git runs the hooks, through `pre-commit` ([build.md](build.md), "Hooks"). Nobody runs a hook by hand, because the
pre-push hook runs `./gradlew check` on the whole repository and the fixers modify files outside the change. Nobody
skips or redirects a hook: what a hook refuses is a finding to fix.

Under Claude Code, `.claude/settings.json` runs `.claude/hooks/guard-bash.sh` before each command of the Bash tool.
The guard needs `jq` and refuses every command when `jq` is missing. It refuses:

- a hook run by hand: `pre-commit run`, `python -m pre_commit run`, a file of `.git/hooks/`;
- a way around the hooks: `--no-verify`, `git commit -n`, `SKIP=` before a git command, `core.hooksPath`;
- in a subagent, inside the repository: `git commit`, `git push`, `git reset`, `git rebase`, `git merge`,
  `git cherry-pick`, `git revert`, `git am`, and `git tag` other than a listing.

The guard reads a command where the shell would run it: a commit message or a search that quotes one of these
commands passes. It never refuses `git push` nor `git tag` in the main session. The guard reads the text of the
command only: `xargs`, `find -exec`, an alias or a command built at run time escape it, and the rule applies all
the same. Codex and Antigravity have no such guard: there the rules are held by the roles alone.

## A change of a rule, a skill, a role or an agent definition

- A rule keeps its identifier when its text changes: `L` in [AGENTS.md](../../AGENTS.md), `P` in
  [performance.md](performance.md), `S` in [security.md](security.md). A new rule takes the next number of its
  series. Another page cites a rule by its identifier and a link, never by a copy of its text.
- The text of a role changes in its role file alone. A change of one agent definition is made in the three
  runtimes: same roles, same tools, same sentence that sends the agent to its role file.
- The calls of the scripts in the `execute` skill match the usage line of each script, argument for argument.
- A change of `task-brief`, of `review-package` or of the guard is tried before the owner reads its diff: the two
  scripts on a throwaway repository under `~/.cache/vision-display/scratchpad/tmp`, the guard outside any hook, with
  hook inputs on its standard input.
- The skills, the roles and this page follow the tone of [writing.md](writing.md).

## What holds these rules

| Rule | Held by |
|---|---|
| a subagent never commits, pushes, creates a tag or moves HEAD | under Claude Code, the guard; in Codex and Antigravity, the role |
| no hook run by hand, no hook skipped | under Claude Code, the guard; in Codex and Antigravity, the rule alone |
| the reviewed tree is the tested tree and the committed tree | `review-package`, which writes nothing while a file is unstaged or untracked; the checks of the controller before and after each commit |
| a brief holds its whole task and nothing else | `task-brief`, which fails on an unknown id, an id written twice and a code block that never closes |
| a reviewer changes nothing | the role; the tool list of the agent definition in Claude Code and Antigravity; the checks of the controller before each commit |
| every finding is fixed or has its ruling | the fix reviewer; the branch reviewer, which reads the rulings; the final report to the owner |
| one commit per task, fixups folded before the report | the controller; the line `Autosquash` of the ledger |
| specs and plans stay outside the repository | review, by the owner, of each diff |
| the skills, the roles and this page follow [writing.md](writing.md) | review; for this page, the pre-commit hook from lot 1 |

## To confirm

These points are not verified. Each one names what settles it.

- The guard recognises a subagent by the field `agent_id` of the hook input. Observed on 2026-12-08 with Claude
  Code 2.1.339: the guard refused `git rebase --show-current-patch` in a subagent. The hooks reference of Claude Code
  says that the field is absent in the main session; that side was not observed. The first `git commit` of the main
  session settles it: the guard lets it pass.
- `"onFailure": "block"` in `.claude/settings.json` needs Claude Code 2.1.295 or later. On an older version, a
  failure of the guard other than its exit code 2 does not block the command.
- Whether Antigravity reads `.agents/agents.json` in this form and the skills of `.agents/skills/`: the first run of
  a skill under Antigravity.
- Whether Codex can limit the tools of an agent definition: its documentation, at the first run under Codex.
- The model of each tier in each runtime is the mapping in use on 2026-12-08; the owner changes it when a runtime
  renames its models.
