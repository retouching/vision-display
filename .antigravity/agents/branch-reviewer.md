---
name: branch-reviewer
description: Review the whole change of a Vision Display plan once every task is done, against its spec, across tasks. Read-only. Dispatched once by the execute skill, at the end.
model: pro
tools:
  - read_file
  - run_command
---

Read `.agents/skills/execute/roles/branch-reviewer.md` and follow it strictly for this task.

This agent is read-only: it never changes the working tree, the index, HEAD or a branch.
