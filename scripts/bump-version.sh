#!/bin/sh
set -eu

if [ "$#" -ne 0 ]; then
    echo "Usage: $0" >&2
    exit 1
fi

repo_root=$(git rev-parse --show-toplevel)
mod_file="$repo_root/mod.hjson"

if [ ! -f "$mod_file" ]; then
    echo "Error: mod.hjson not found at $mod_file" >&2
    exit 1
fi

tmp_file="$mod_file.tmp.$$"
trap 'rm -f "$tmp_file"' EXIT HUP INT TERM

awk -v BINMODE=3 '
    BEGIN {
        found = 0
        failed = 0
        sq = sprintf("%c", 39)
    }
    {
        line = $0
        cr = ""
        if (length(line) > 0 && substr(line, length(line), 1) == "\r") {
            cr = "\r"
            line = substr(line, 1, length(line) - 1)
        }
        if (!found && match(line, /^[ \t]*version:[ \t]*/)) {
            key_part = substr(line, 1, RLENGTH)
            rest = substr(line, RLENGTH + 1)
            open_q = ""
            close_q = ""
            tail = ""
            val = rest
            first_ch = substr(rest, 1, 1)
            if (first_ch == "\"" || first_ch == sq) {
                rest_after_q = substr(rest, 2)
                end_q = index(rest_after_q, first_ch)
                if (end_q == 0) {
                    failed = 1
                    print "Error: Unclosed quote in version line: " line > "/dev/stderr"
                    exit 1
                }
                open_q = first_ch
                val = substr(rest_after_q, 1, end_q - 1)
                close_q = first_ch
                tail = substr(rest_after_q, end_q + 1)
            } else {
                ws = match(rest, /[ \t]/)
                if (ws > 0) {
                    val = substr(rest, 1, ws - 1)
                    tail = substr(rest, ws)
                }
            }
            if (match(val, /[0-9]+\.[0-9]+\.[0-9]+/) && substr(val, RSTART + RLENGTH, 1) != ".") {
                ver_prefix = substr(val, 1, RSTART - 1)
                core = substr(val, RSTART, RLENGTH)
                ver_suffix = substr(val, RSTART + RLENGTH)
                split(core, parts, ".")
                next_patch = parts[3] + 1
                new_val = ver_prefix parts[1] "." parts[2] "." next_patch ver_suffix
                print key_part open_q new_val close_q tail cr
                print "Bumped mod.hjson version: " val " -> " new_val > "/dev/stderr"
                found = 1
                next
            }
            failed = 1
            print "Error: Unsupported version format: " val > "/dev/stderr"
            exit 1
        }
        print line cr
    }
    END {
        if (failed) {
            exit 1
        }
        if (!found) {
            print "Error: Could not find version field in mod.hjson" > "/dev/stderr"
            exit 1
        }
    }
' "$mod_file" > "$tmp_file"

mv "$tmp_file" "$mod_file"
