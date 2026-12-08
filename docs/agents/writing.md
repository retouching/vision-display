# Writing

This page holds two things: the tone of every document of the repository, the pages for agents included, and the
rules of the pages written for the people who run the plugin, call the API or write an encoder.

## The languages

| Text | Language |
|---|---|
| code, Javadoc, log lines, messages, the pages of `docs/`, `AGENTS.md`, the skills, the roles, commit messages | English |
| `ROADMAP.md`, the specs, the plans, the reports and the questions to the owner | French |

- A text that a plan copies into the repository (a Javadoc, a message, a line of a page) is written in English in
  the plan.
- The spelling is British, as in the existing pages: `behaviour`, `colour`, `licence`.

## The tone

The tone holds for every page of `docs/`, for `AGENTS.md`, for the skills and the roles of `.agents/`, for the
Javadoc, for the log lines and for the texts of `messages.yml` that players read.

- The tone is neutral: neither familiar, nor emphatic, nor dramatic. A sentence states a fact, a rule or a step.
- No first- or second-person pronoun: `you`, `your`, `yours`, `yourself`, `we`, `our`, `ours`, `us`, `I`.
- A rule may be a bare imperative.
- When the actor matters, the sentence names its role. In the pages for agents: the implementer, the controller,
  the task reviewer, an agent, the owner. In the pages for people: the administrator, the developer, the calling
  plugin, the player, the writer and the reader of a `.vf` file.
- A sentence is in the present tense, with the thing it describes as its subject. The future is kept for what a
  later lot delivers, and the sentence names the lot.
- No contraction, no exclamation mark, no rhetorical question.
- No praise of the product, and no adjective of quality in place of a number. A claim of speed or of size gives
  the measured number and what was measured. In a page for agents, the number is quoted from "Measured" of
  [performance.md](performance.md).
- One word names one concept: the list is "The words" of [architecture.md](architecture.md). A page for people uses
  the same words and defines each one at its first use, since it never links there.
- `docs/vf/` writes a requirement with a lowercase `must`, and a recommendation with `should` followed by its
  reason. Neither word is written in capitals.
- Lines are wrapped at 120 columns. A table is a Markdown table.

| Never | Write |
|---|---|
| `You should never block a server thread.` | Never block a server thread. |
| `We check the size before we allocate.` | The reader checks the size before any allocation. |
| `You implement one task of the plan.` | The implementer implements one task of the plan. |
| `Make sure you put your image in the media folder!` | The image goes in the `media/` folder of the plugin. |

The texts of `messages.yml` are written at lot 5, under the rules of "Commands and messages" in
[platforms.md](platforms.md). The pair below shows their tone only:

| Never | Write |
|---|---|
| `Oops, you are not allowed to do that!` | `Permission visiondisplay.command.create required.` |

The shape of a Javadoc comment is in "Javadoc and comments" of [java.md](java.md) and in "Javadoc" of
[api.md](api.md); the shape of a log line is in "Logging" of [java.md](java.md).

## The readers and their pages

None of these pages exists yet. Each one arrives with the lot of the table.

| Folder | Reader | The reader knows | The reader wants |
|---|---|---|---|
| `docs/usage/` | the administrator, who installs and configures the plugin | how to run a Minecraft server: the plugins folder, a YAML file, the console. No Java | to install, to configure, to run a command, to fix an error |
| `docs/api/` | the developer of a third-party plugin | Java, the Bukkit API, Gradle or Maven. Nothing of the inside of Vision Display | to do one task with the API, and to know the contract of each call |
| `docs/vf/` | the author of an encoder or of a reader, in any language | binary formats. Neither Java nor Minecraft | the rule for each byte, and the files that prove an implementation |

| Page | Holds | Lot |
|---|---|---|
| `docs/usage/installation.md` | the requirements, the platforms, the Minecraft versions checked in game | 5 |
| `docs/usage/commands.md` | the commands and their permissions | 5 |
| `docs/usage/sources.md` | image, GIF, URL, video, per-player content | 8 |
| `docs/usage/configuration.md` | `config.yml`, `screens.yml`, `messages.yml` | 5, completed at lot 8 with the `url` and `limits` sections |
| `docs/usage/encoding.md` | the command line | 10 |
| `docs/api/threading.md` | the thread guarantees, the case of Folia | 6 |
| `docs/api/getting-started.md` | the Maven dependency, a first screen | 7 |
| `docs/api/sources.md` | global and per-player sources, a custom source, indexed frames | 7 |
| `docs/api/playback.md` | play, pause, seek, the events | 9 |
| `docs/vf/format.md` | the format, byte by byte | 9, before the code of the reader |
| `docs/vf/palettes.md` | the table of colours, the computation of the hash | 9 |
| `docs/vf/conformance.md` | the reference files, the rules for an encoder | 9 |

Lot 12 holds the review of every page, before the first release.

- A page for people describes what its reader can see, type or call. It never names a module, an internal package,
  a class outside `party.maigo.visiondisplay.api`, nor the work of the agents.
- A page for people never links to `AGENTS.md` nor to a page of `docs/agents/`.
- A page is plain Markdown, readable as it is in the repository, with relative links.
- A page changes in the commit of the change it describes.
- A guide of `docs/api/` shows examples and sends the reader to the Javadoc for the detail of a method. Its code is
  copied from a class of `api/src/snippets/java`, which `check` compiles ([build.md](build.md)).
- `docs/vf/` is the authority on the format, for any encoder in any language. A change of one of its pages changes
  the format: it goes through the cycle of [workflow.md](workflow.md), never through a change of documentation
  alone.

## Sentences

- One idea per sentence. The subject is the actor: `The reader checks the size`, never `The size is checked`.
- A number has its unit. When a number exists, the sentence gives it.
- A command, a key, a file name and a value are in a code span, written as the reader types them.
- An example uses a real command, a real key or a real type of the project, never `foo`.
- A step holds one action, then what the reader sees when the action worked.
- An error is described by the message the reader sees, its cause, and what to do.

## Patterns that are never written

| Pattern | Never | Write |
|---|---|---|
| empty words | `Vision Display leverages a robust, cutting-edge pipeline to seamlessly render images.` | Vision Display converts an image to the colours of the map palette and sends it as map packets. |
| binary contrast | `A screen is not an entity. It is a wall of maps.` | A screen is a wall of maps in item frames. |
| preamble | `Before going further, it is worth explaining what a source is.` | A source names the content of a screen: an image, a GIF, a URL or a `.vf` video. |
| false revelation | `What most administrators miss: the address filter runs after DNS resolution.` | The address filter runs after DNS resolution and at each redirect. |
| emphasis on importance | `A mistake in the API is paid by every plugin.` | A change of a public signature breaks the plugins compiled against the previous release. |
| metadiscourse | `This section explains how to list the screens. As seen above, screens matter.` | `/vd list` lists the screens. |
| vague attribution | `Experts agree that a low frame rate is enough.` | `--fps` sets the frame rate of the encoded video. |
| em dash | `A group loses its last viewer — it is destroyed after a grace period.` | A group that loses its last viewer is destroyed after a grace period. |
| emoji | `## 🚀 Installation` | `## Installation` |
| decorative bold | `The file **must** be under the **media/** folder.` | The file must be under the `media/` folder. |
| summarising ending | `In summary, encoding a video is simple and fast.` | The page ends on its last step: `verify <file.vf>` checks the encoded file. |
| vague quantity | `A large screen uses a lot of memory.` | A frame of a 4 × 3 screen is 196,608 bytes: 512 by 384 pixels, one byte per pixel. |
| inanimate subject with a human verb | `core never sees an RGB pixel.` | `core` works on indexed frames only. |
| synonym cycling | `The screen shows the image. The display then updates the picture on the panel.` | The screen shows the image, then updates it. |

- A vague attribution is fixed by naming the source or by removing the claim. No source is invented.
- A contrast stays when the reader would otherwise do the first thing:
  `A task that breaks the cache is fixed, never excluded.`
- Bold marks the title of a rule and nothing else.
- Three texts escape these rules: a pattern quoted as an example to avoid, in a code span; the name of a product;
  a text that Minecraft or Bukkit imposes.

## The shape of a page

A page starts with what its reader needs and ends on its last fact or its last step. A heading names a task or a
thing, never a question.

A page of `docs/usage/`:

```markdown
# <What the administrator installs, configures or runs>

<One paragraph: what the page covers, and what the reader has at the end.>

## Requirements

<What is in place before the first step: versions, files, permissions.>

## <A task, named by its result>

1. <One action, with the command or the key as typed.>
2. <What the reader sees when the action worked.>

## Reference

| <Command or key> | <Arguments or type> | <Default> | <Effect> |
|---|---|---|---|

## Errors

| Message | Cause | Fix |
|---|---|---|
```

A guide of `docs/api/`:

```markdown
# <What the developer does with the API>

<One paragraph: the task, and the types of the API it uses.>

## <A task, named by its result>

<The example, copied from a class of the compiled snippets.>

<The contract the example relies on: the thread, the ownership, the failure. The Javadoc has the detail.>

## Errors

| Exception | Thrown when | What the calling plugin does |
|---|---|---|
```

A page of `docs/vf/`:

```markdown
# <The part of the format>

<One paragraph: what the part holds, and where it sits in a file.>

## <A structure>

| Offset | Size | Type | Name | Meaning |
|---|---|---|---|---|

## Rules for a writer

- A writer must <requirement>.

## Rules for a reader

- A reader must <requirement>.
- A reader should <recommendation>, because <reason>.
```

## What holds these rules

| Rule | Held by |
|---|---|
| no first- or second-person pronoun in the Markdown files of `docs/` and in `AGENTS.md` | the pre-commit hook ([build.md](build.md), "Hooks"), from lot 1; review until then |
| the same rule in the skills, the roles, the Javadoc, the log lines and `messages.yml` | review |
| the patterns that are never written | review |
| a page for people names nothing internal and never links to the pages for agents | review |
| the shape of a page | review |
| a page changes in the commit of the change it describes | review |
| the code of a guide compiles | the compilation of the snippets, in `check` |

A change of documentation alone is outside the cycle of [workflow.md](workflow.md): the owner reads its diff. Inside
the cycle, the task reviewer checks the texts of the task against this page.

The hook searches for these words with `grep`, which every machine and every runner has:

```
\b(you|your|yours|yourself|we|our|ours|us|I)\b
```

- Every word but `I` matches in any case: `You` and `OUR` are matches.
- `I` matches as a capital letter only, and `I/O` is no match.
- The hook blanks the fenced blocks and the code spans of a file before the search, and keeps the line numbers. A
  quotation of code, a command, a pattern or a text to avoid goes in a code span or in a fenced block, and passes.
- A code span that holds one of these words stays on one line.
- A unit or an abbreviation that collides with a word (`us/op`) is written in a code span.
- A match prints the file, the line and the word, and refuses the commit.
- A sentence is never moved into a code span to pass the hook: it is rewritten with the role or with the
  imperative.

The two searches that give this behaviour:

```
grep -n -i -w -E 'you|your|yours|yourself|we|our|ours|us'
grep -n -E '(^|[^[:alnum:]_])I([^[:alnum:]_/]|$)'
```
