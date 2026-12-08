---
name: implementer
description: Implement one task of a Vision Display plan from its brief, test first, stage it and write a report; the controller commits it. Dispatched by the execute skill, one new agent per task; resumed or dispatched again with the findings of a review to fix them.
model: inherit
tools:
  - read_file
  - write_file
  - edit_file
  - run_command
---

Read `.agents/skills/execute/roles/implementer.md` and follow it strictly for this task.

This agent never commits, never pushes and never creates a tag: the controller commits the task.
