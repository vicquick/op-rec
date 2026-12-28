#!/bin/bash
# Starts an installed OP-Rec on a virtual screen and checks that its window opens and stays open.
# usage: smoke-test.sh <path to op-rec>    needs xvfb-run and xdotool
set -euo pipefail
export HOME; HOME=$(mktemp -d)
export SKIKO_RENDER_API=SOFTWARE
# shellcheck disable=SC2016  # the inner shell expands these
xvfb-run -a -s '-screen 0 1280x720x24' bash -c '
    "$1" > "$HOME/log" 2>&1 & app=$!
    for _ in $(seq 60); do
        sleep 0.5
        kill -0 $app 2>/dev/null || break
        if xdotool search --onlyvisible --name "OP-Rec" >/dev/null 2>&1; then
            sleep 5
            if kill -0 $app 2>/dev/null && ! grep -q Exception "$HOME/log"; then echo "OP-Rec starts"; kill $app; exit 0; fi
            break
        fi
    done
    echo "OP-Rec did not start:"; cat "$HOME/log"; kill $app 2>/dev/null; exit 1
' _ "$1"
