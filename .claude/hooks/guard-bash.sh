#!/usr/bin/env bash
# Guard of the Bash tool under Claude Code (PreToolUse hook of .claude/settings.json).
#
# It reads the hook input on standard input and refuses three families of commands:
#   1. a git hook run by hand: `pre-commit run`, `python -m pre_commit run`, a file of `.git/hooks/`;
#   2. a way around the git hooks: `--no-verify`, `git commit -n`, `SKIP=` before git, `core.hooksPath`;
#   3. in a subagent, inside the project: a git command that commits, pushes, tags or moves HEAD.
#
# A command is judged where the shell would run it: a word of a quoted string, of a commit message or of a
# here-document is data and passes. Everything else passes without output. The main session keeps `git push` and
# `git tag`. Rules: docs/agents/build.md ("Hooks"), AGENTS.md ("Git"), docs/agents/workflow.md.
#
# Exit codes: 0 with a JSON decision on standard output for a refusal, 0 without output for a pass, 2 when the
# guard cannot work (jq missing, input unreadable): Claude Code then blocks the command and shows the message.

LC_ALL=C

RUN_REASON='Git runs the hooks at a commit or a push: never run one by hand (docs/agents/build.md, Hooks).'
SKIP_REASON='Never skip or redirect a git hook: no --no-verify, no git commit -n, no SKIP=, no core.hooksPath.'
SKIP_REASON+=' What a hook refuses is a finding to fix (docs/agents/build.md, Hooks).'
SUBAGENT_REASON='A subagent never commits, pushes, tags or moves HEAD in the project: the main session does'
SUBAGENT_REASON+=' (AGENTS.md, Git). Stage with git add, unstage with git restore --staged, list tags with git tag -l.'

MAX_DEPTH=4
WINDOW=2048
MARGIN=8
depth=0

fail() {
    printf 'guard-bash: %s\n' "$1" >&2
    exit 2
}

# Prints the refusal that Claude Code reads. The reasons above hold no character that JSON escapes.
deny() {
    printf '{"hookSpecificOutput":{"hookEventName":"PreToolUse","permissionDecision":"deny",'
    printf '"permissionDecisionReason":"%s"}}\n' "$1"
    exit 0
}

command -v jq > /dev/null 2>&1 \
    || fail 'jq is not installed, so no Bash command can be checked. Install jq (https://jqlang.org), then run the command again.'

BAD_INPUT='the hook input is not the JSON that Claude Code sends, so the command cannot be checked.'

parsed=$(jq -r '
    if type == "object" then
        "ok",
        (.agent_id // "" | tostring | gsub("\n"; " ")),
        (.cwd // "" | tostring | gsub("\n"; " ")),
        (.tool_input.command // "" | tostring),
        "end"
    else
        error("not an object")
    end' 2> /dev/null) || fail "$BAD_INPUT"

[[ $parsed == ok$'\n'*$'\n'*$'\n'*$'\n'end ]] || fail "$BAD_INPUT"
parsed=${parsed#ok$'\n'}
parsed=${parsed%$'\n'end}
agent_id=${parsed%%$'\n'*}
parsed=${parsed#*$'\n'}
start_dir=${parsed%%$'\n'*}
command=${parsed#*$'\n'}

lower=${command,,}
case $lower in
    *commit* | *no-veri* | *skip=* | *hookspath* | *.git/hooks/*) ;;
    *) [[ -n $agent_id && $lower == *git* ]] || exit 0 ;;
esac

project=''
if [[ -n ${CLAUDE_PROJECT_DIR-} ]]; then
    project=$(realpath -m -- "$CLAUDE_PROJECT_DIR" 2> /dev/null)
fi

# True when the directory $1 is inside the project, or when that cannot be told.
in_project() {
    local dir
    [[ -n $project && -n $1 ]] || return 0
    dir=$(realpath -m -- "$1" 2> /dev/null) || return 0
    [[ $dir/ == "$project"/* ]]
}

# The directory that `cd $2` or `git -C $2` reaches from the directory $1. Empty when it cannot be told.
reach() {
    case $2 in
        /*) printf '%s' "$2" ;;
        '~') printf '%s' "${HOME-}" ;;
        '~/'*) printf '%s' "${HOME-}/${2#'~/'}" ;;
        *) [[ -n $1 ]] && printf '%s' "$1/$2" ;;
    esac
    return 0
}

end_word() {
    if ((has)); then
        if ((drop)); then
            drop=0
        else
            words+=("$cur")
            quoted+=("$isq")
        fi
    fi
    cur=''
    has=0
    isq=0
}

end_segment() {
    drop=0
    if ((${#words[@]} > 0)); then
        check_segment
    fi
    words=()
    quoted=()
}

# True when the unquoted word $1 is one of the words from the index $2 on.
has_word() {
    local k
    for ((k = $2; k < n; k++)); do
        [[ ${words[k]} == "$1" && ${quoted[k]} == 0 ]] && return 0
    done
    return 1
}

is_hook_file() {
    [[ $1 == .git/hooks/?* || $1 == */.git/hooks/?* ]]
}

check_git() {
    local j=$1 dir=$curdir w low sub k letters l listing key

    while ((j < n)); do
        w=${words[j]}
        case $w in
            -c | --config-env)
                low=${words[j + 1]-}
                low=${low,,}
                [[ $low == core.hookspath* ]] && deny "$SKIP_REASON"
                ((j += 2))
                ;;
            --config-env=*)
                low=${w#--config-env=}
                low=${low,,}
                [[ $low == core.hookspath* ]] && deny "$SKIP_REASON"
                ((j += 1))
                ;;
            -C)
                dir=$(reach "$dir" "${words[j + 1]-}")
                ((j += 2))
                ;;
            --git-dir | --work-tree | --namespace | --super-prefix | --attr-source) ((j += 2)) ;;
            -*) ((j += 1)) ;;
            *) break ;;
        esac
    done
    ((j < n)) || return 0
    sub=${words[j]}
    ((j += 1))

    case $sub in
        commit)
            k=$j
            while ((k < n)); do
                w=${words[k]}
                if ((quoted[k])); then
                    ((k += 1))
                    continue
                fi
                case $w in
                    --) break ;;
                    --no-veri | --no-verif | --no-verify) deny "$SKIP_REASON" ;;
                    -m | -F | -C | -c | -t | --message | --file | --author | --date | --cleanup | --template)
                        ((k += 1))
                        ;;
                    --trailer | --reuse-message | --reedit-message | --fixup | --squash | --pathspec-from-file)
                        ((k += 1))
                        ;;
                    --*) ;;
                    -?*)
                        letters=${w#-}
                        while [[ -n $letters ]]; do
                            l=${letters:0:1}
                            letters=${letters:1}
                            case $l in
                                n) deny "$SKIP_REASON" ;;
                                m | F | C | c | t)
                                    [[ -z $letters ]] && ((k += 1))
                                    break
                                    ;;
                                [A-Za-z]) ;;
                                *) break ;;
                            esac
                            [[ $l == [uS] ]] && break
                        done
                        ;;
                esac
                ((k += 1))
            done
            ;;
        push | merge | am | rebase | cherry-pick | revert)
            for ((k = j; k < n; k++)); do
                w=${words[k]}
                [[ $w == -- ]] && break
                ((quoted[k])) && continue
                [[ $w == --no-veri || $w == --no-verif || $w == --no-verify ]] && deny "$SKIP_REASON"
            done
            ;;
        config)
            key=-1
            for ((k = j; k < n; k++)); do
                low=${words[k],,}
                case $low in
                    get | --get | --get-all | --get-regexp | unset | --unset | --unset-all)
                        key=-1
                        break
                        ;;
                    core.hookspath)
                        key=$k
                        break
                        ;;
                esac
            done
            if ((key >= 0 && key + 1 < n)) && [[ ${words[key + 1]} != -* ]]; then
                deny "$SKIP_REASON"
            fi
            ;;
    esac

    [[ -n $agent_id ]] || return 0
    in_project "$dir" || return 0
    case $sub in
        commit | push | reset | rebase | merge | cherry-pick | revert | am) deny "$SUBAGENT_REASON" ;;
        tag)
            listing=1
            ((j < n)) && listing=0
            has_word -l "$j" && listing=1
            has_word --list "$j" && listing=1
            ((listing)) || deny "$SUBAGENT_REASON"
            ;;
    esac
    return 0
}

check_segment() {
    local n=${#words[@]} i=0 k w cmd low skip=0

    while ((i < n)); do
        w=${words[i]}
        if [[ $w =~ ^[A-Za-z_][A-Za-z0-9_]*= ]]; then
            [[ $w == SKIP=* ]] && skip=1
            low=${w,,}
            [[ $low == *core.hookspath* ]] && deny "$SKIP_REASON"
            ((i += 1))
            continue
        fi
        case $w in
            if | then | else | elif | do | while | until | '!' | '{') ((i += 1)) ;;
            time | exec | command | builtin | nohup | sudo) ((i += 1)) ;;
            env)
                ((i += 1))
                while ((i < n)) && [[ ${words[i]} == -* ]]; do
                    [[ ${words[i]} == -u || ${words[i]} == -C || ${words[i]} == -S ]] && ((i += 1))
                    ((i += 1))
                done
                ;;
            rtk)
                ((i += 1))
                [[ ${words[i]-} == proxy || ${words[i]-} == test || ${words[i]-} == err ]] && ((i += 1))
                ;;
            *) break ;;
        esac
    done
    ((i < n)) || return 0

    w=${words[i]}
    cmd=${w##*/}
    case $cmd in
        cd)
            [[ -n ${words[i + 1]-} ]] && curdir=$(reach "$curdir" "${words[i + 1]}")
            ;;
        export | declare | typeset | readonly | local)
            for ((k = i + 1; k < n; k++)); do
                low=${words[k],,}
                [[ ${words[k]} == SKIP || ${words[k]} == SKIP=* || $low == *core.hookspath* ]] && deny "$SKIP_REASON"
            done
            ;;
        eval)
            analyze "${words[*]:i+1}" "$curdir"
            ;;
        bash | sh | zsh | dash | ksh)
            for ((k = i + 1; k < n; k++)); do
                w=${words[k]}
                if [[ $w == -o || $w == -O ]]; then
                    ((k += 1))
                elif [[ $w == -*c* && $w != --* ]]; then
                    analyze "${words[k + 1]-}" "$curdir"
                    break
                elif [[ $w != -* ]]; then
                    is_hook_file "$w" && deny "$RUN_REASON"
                    break
                fi
            done
            ;;
        pre-commit)
            has_word run "$((i + 1))" && deny "$RUN_REASON"
            ;;
        python | python3 | python3.* | uv | uvx | pipx)
            for ((k = i + 1; k < n; k++)); do
                if [[ ${words[k]} == pre_commit || ${words[k]} == pre-commit ]]; then
                    has_word run "$((k + 1))" && deny "$RUN_REASON"
                    break
                fi
            done
            ;;
        git)
            ((skip)) && deny "$SKIP_REASON"
            check_git "$((i + 1))"
            ;;
        *)
            is_hook_file "$w" && deny "$RUN_REASON"
            ;;
    esac
    return 0
}

# Keeps the text to read in a short window, `src`, and the text after it in `later`: bash reads one character of a
# string in a time that grows with the length of the string. After a call, `src` holds at least MARGIN characters
# from `pos` on, unless the text ends before.
fit() {
    if ((len - pos > 2 * WINDOW)); then
        later=${src:pos+WINDOW}$later
        src=${src:pos:WINDOW}
        pos=0
        len=${#src}
    elif ((len - pos < MARGIN)) && [[ -n $later ]]; then
        src=${src:pos}${later:0:WINDOW}
        later=${later:WINDOW}
        pos=0
        len=${#src}
    fi
    return 0
}

# Puts all the text left to read in `src`, for a search whose end has no bound.
whole() {
    [[ -n $later ]] || return 0
    src=${src:pos}$later
    later=''
    pos=0
    len=${#src}
}

read_heredoc_delimiter() {
    local strip=0 delim='' d

    fit
    if [[ ${src:pos:1} == '-' ]]; then
        strip=1
        ((pos += 1))
    fi
    while fit && [[ ${src:pos:1} == ' ' || ${src:pos:1} == $'\t' ]]; do
        ((pos += 1))
    done
    while fit && ((pos < len)); do
        d=${src:pos:1}
        case $d in
            ' ' | $'\t' | $'\n' | ';' | '&' | '|' | '(' | ')' | '<' | '>') break ;;
            "'" | '"') ((pos += 1)) ;;
            '\')
                delim+=${src:pos+1:1}
                ((pos += 2))
                ;;
            *)
                delim+=$d
                ((pos += 1))
                ;;
        esac
    done
    [[ -n $delim ]] && heredocs+=("$strip$delim")
}

skip_heredocs() {
    local entry strip delim tail body line

    ((${#heredocs[@]} > 0)) || return 0
    whole
    for entry in "${heredocs[@]}"; do
        strip=${entry:0:1}
        delim=${entry:1}
        if [[ $strip == 0 ]]; then
            tail=${src:pos}
            if [[ $tail == "$delim" || $tail == "$delim"$'\n'* ]]; then
                ((pos += ${#delim}))
                continue
            fi
            body=${tail%%$'\n'"$delim"$'\n'*}
            if [[ $body != "$tail" ]]; then
                ((pos += ${#body} + 1 + ${#delim}))
            else
                pos=$len
            fi
        else
            while ((pos < len)); do
                tail=${src:pos}
                line=${tail%%$'\n'*}
                ((pos += ${#line}))
                while [[ $line == $'\t'* ]]; do
                    line=${line#$'\t'}
                done
                [[ $line == "$delim" ]] && break
                ((pos += 1))
            done
        fi
    done
    heredocs=()
}

# Reads the commands of `src` from `pos` on, until the end of `src` or until the closing `$1` (")", "`" or none),
# and checks each simple command when it ends.
parse() {
    local term=$1 curdir=$curdir c next rest run cur='' has=0 isq=0 drop=0
    local -a words=() quoted=()

    while fit && ((pos < len)); do
        c=${src:pos:1}
        case $c in
            "'")
                rest=${src:pos+1}
                run=${rest%%\'*}
                if [[ $run == "$rest" && -n $later ]]; then
                    whole
                    rest=${src:pos+1}
                    run=${rest%%\'*}
                fi
                cur+=$run
                has=1
                isq=1
                ((pos += ${#run} + 2))
                ;;
            '"')
                ((pos += 1))
                has=1
                isq=1
                while fit && ((pos < len)); do
                    rest=${src:pos}
                    run=${rest%%[\"\\\$\`]*}
                    if [[ -n $run ]]; then
                        cur+=$run
                        ((pos += ${#run}))
                        continue
                    fi
                    c=${src:pos:1}
                    case $c in
                        '"')
                            ((pos += 1))
                            break
                            ;;
                        '\')
                            cur+=${src:pos+1:1}
                            ((pos += 2))
                            ;;
                        '`')
                            ((pos += 1))
                            parse '`'
                            ;;
                        *)
                            if [[ ${src:pos+1:1} == '(' ]]; then
                                ((pos += 2))
                                parse ')'
                            else
                                cur+=$c
                                ((pos += 1))
                            fi
                            ;;
                    esac
                done
                ;;
            '\')
                next=${src:pos+1:1}
                if [[ $next != $'\n' ]]; then
                    cur+=$next
                    has=1
                fi
                ((pos += 2))
                ;;
            '$')
                next=${src:pos+1:1}
                case $next in
                    '(')
                        ((pos += 2))
                        parse ')'
                        has=1
                        isq=1
                        ;;
                    "'")
                        ((pos += 2))
                        has=1
                        isq=1
                        while fit && ((pos < len)); do
                            c=${src:pos:1}
                            if [[ $c == "'" ]]; then
                                ((pos += 1))
                                break
                            fi
                            if [[ $c == '\' ]]; then
                                cur+=${src:pos+1:1}
                                ((pos += 2))
                            else
                                cur+=$c
                                ((pos += 1))
                            fi
                        done
                        ;;
                    '{')
                        rest=${src:pos}
                        run=${rest%%\}*}
                        if [[ $run == "$rest" && -n $later ]]; then
                            whole
                            rest=$src
                            run=${rest%%\}*}
                        fi
                        cur+=$run
                        has=1
                        isq=1
                        ((pos += ${#run} + 1))
                        ;;
                    *)
                        cur+=$c
                        has=1
                        ((pos += 1))
                        ;;
                esac
                ;;
            '`')
                ((pos += 1))
                if [[ $term == '`' ]]; then
                    end_word
                    end_segment
                    return 0
                fi
                parse '`'
                has=1
                isq=1
                ;;
            ')')
                end_word
                end_segment
                ((pos += 1))
                [[ $term == ')' ]] && return 0
                ;;
            '(')
                end_word
                end_segment
                ((pos += 1))
                parse ')'
                ;;
            ' ' | $'\t')
                end_word
                ((pos += 1))
                ;;
            $'\n')
                end_word
                end_segment
                ((pos += 1))
                skip_heredocs
                ;;
            ';' | '&' | '|')
                end_word
                end_segment
                ((pos += 1))
                ;;
            '<' | '>')
                if [[ $c == '<' && ${src:pos+1:1} == '<' && ${src:pos+2:1} == '<' ]]; then
                    end_word
                    ((pos += 3))
                    drop=1
                elif [[ $c == '<' && ${src:pos+1:1} == '<' ]]; then
                    end_word
                    ((pos += 2))
                    read_heredoc_delimiter
                else
                    if ((isq == 0)) && [[ $cur =~ ^[0-9]+$ ]]; then
                        cur=''
                        has=0
                    fi
                    end_word
                    ((pos += 1))
                    while [[ ${src:pos:1} == '>' || ${src:pos:1} == '&' || ${src:pos:1} == '|' ]]; do
                        ((pos += 1))
                    done
                    drop=1
                fi
                ;;
            '#')
                if ((has)); then
                    cur+=$c
                    ((pos += 1))
                else
                    rest=${src:pos}
                    run=${rest%%$'\n'*}
                    if [[ $run == "$rest" && -n $later ]]; then
                        whole
                        rest=$src
                        run=${rest%%$'\n'*}
                    fi
                    ((pos += ${#run}))
                fi
                ;;
            *)
                cur+=$c
                has=1
                ((pos += 1))
                ;;
        esac
    done
    end_word
    end_segment
    return 0
}

# Checks every simple command of the command line $1, run from the directory $2.
analyze() {
    ((depth < MAX_DEPTH)) || return 0
    ((depth += 1))
    local src=$1 curdir=$2 pos=0 later=''
    local len=${#src}
    local -a heredocs=()
    parse ''
    ((depth -= 1))
    return 0
}

analyze "$command" "$start_dir"
exit 0
