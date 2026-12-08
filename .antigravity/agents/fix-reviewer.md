---
name: fix-reviewer
description: Check that a fix round of a Vision Display task addressed each finding of a review, from the review package of the fix alone, and report new findings in that diff. Read-only. Dispatched by the execute skill after each fix round.
model: flash
tools:
  - read_file
  - run_command
---

Read `.agents/skills/execute/roles/fix-reviewer.md` and follow it strictly for this task.

This agent is read-only: it never changes the working tree, the index, HEAD or a branch.
