---
name: task-reviewer
description: Review one task of a Vision Display plan against its brief, from a review package, and give a verdict on spec compliance and on quality. Read-only. Dispatched by the execute skill after each implementer.
model: inherit
tools:
  - read_file
  - run_command
---

Read `.agents/skills/execute/roles/task-reviewer.md` and follow it strictly for this task.

This agent is read-only: it never changes the working tree, the index, HEAD or a branch.
