---
name: sketch
description: Turn any request of the owner (a bug fix, a small change, a feature, a lot of the roadmap) into a spec for Vision Display that the owner approves, one question at a time, before any plan or code. Use before every code change, or when the owner says "esquisse", "sketch", "spec" or "design".
---

# Sketch

The sketch settles what to build and why, with the owner, before any plan. It ends with a spec file that the owner
has read and approved. It produces no code and no plan, and reads the code only as far as a question needs.

A question and a change of documents alone need no sketch ("Outside the cycle" of
[docs/agents/workflow.md](../../../docs/agents/workflow.md)).

## 1. Understand

- Read `AGENTS.md`, then the pages of `docs/agents/` for the parts that the request touches, and the code it
  touches, as far as the questions to the owner need it.
- When the request is a lot of `ROADMAP.md`, or touches what the design covers, read the design of the whole project
  first: `~/.cache/vision-display/scratchpad/specs/2026-12-08-vision-display.md`. What the design already decides is
  not asked again: the spec quotes it. The spec never contradicts the design without the agreement of the owner. A
  design or a roadmap that is not found stops the sketch: ask the owner.
- Ask the owner one question per message. Each question lists its options, the recommended one first, with its
  reason. The questions cover the intent, what is out of scope, the edge cases, the errors, and what must stay
  compatible: the public API, the `.vf` format, the configuration files, the range of Minecraft versions.
- The owner settles every choice that "Working with the owner" of `AGENTS.md` gives to the owner: the spec leaves
  none of them to the plan nor to the implementer. The agent decides the rest and writes it in the spec.
- The value of each limit is decided here, with what it represents in memory or in throughput. The form of a limit
  is in "Limits" of `docs/agents/security.md`: a key, a default, a ceiling, the behaviour when the limit is reached,
  and `0` never means unlimited. No limit gets a value before the sketch of the lot that delivers it.
- The version of each new library is looked up here, in its repository or its registry, never written from memory.
  The spec names the library, that version, and what S14 of `docs/agents/security.md` asks about it; the owner
  approves them with the spec.
- Stop asking when every section below can be written without a guess.

## 2. Write the spec

Write the spec in French, in `~/.cache/vision-display/scratchpad/specs/<YYYY-MM-DD>-<subject>.md`, never in the
repository. A text that the change copies into the repository (a name, a Javadoc, a message, a log line) is written
in English in the spec. Sections:

- Intention: the problem and the person it serves (the administrator, the developer of a plugin, the player who
  watches).
- Objectifs: what the change must achieve. Non-objectifs: what is out of scope for this spec and may come in a later
  one. Anti-objectifs: what the change must never cause, even as a side effect.
- Ce qui reste, Ce qui part, Ce qui arrive: the behaviour, element by element. For the API, each type and method
  with its signature and its Javadoc contract; for the plugin, each command, permission, configuration key and
  message; for the format, each field with its size and its position; for the engine, each rule with its numbers.
- Erreurs: each refusal, with its exception or its message, and what the caller sees.
- Charge et performance: what the change costs per frame, per viewer and per screen (CPU, bytes sent, memory); its
  limits, each with its default, its ceiling and what the value represents in memory or in throughput; the benchmark
  that measures the change; the in-game measure left to the owner.
- Données et formats: the configuration files, the `.vf` format, what an existing installation keeps after the
  update.
- Compatibilité: the effect on the public API (binary compatibility), on each platform and on the range of Minecraft
  versions.
- Dépendances: each new library, with its version and the date it was looked up.
- Vérifications en jeu: what a running game alone shows, for the owner to check.
- Documents et fichiers à mettre à jour.

Mark each point `[validé]` once the owner has decided it, and `[proposé]` while a proposal of the agent waits for
the owner.

A public element that the spec adds before the first release is `@since 0.1.0`. No spec proposes version 1.0.0, a
push or a tag: these belong to the owner alone.

## 3. Get the approval

Show the owner the path of the spec and a short summary of the open `[proposé]` points. Ask one question per open
point. The sketch is done when no `[proposé]` point is left and the owner approves the spec; then propose the plan
skill.
