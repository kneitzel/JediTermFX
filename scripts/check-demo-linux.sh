#!/bin/bash
# Requires a reserved X11 desktop with Openbox and xdotool, and an absolute launcher path.
set -euo pipefail
launcher=${1:?Pass the packaged bin/JediTermFX path}
[[ $launcher = /* && -x $launcher ]]
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
export HOME=$work SHELL=/bin/bash
export HISTFILE=/dev/null
"$launcher" >demo.log 2>&1 &
app=$!
trap 'kill "$app" 2>/dev/null || true; tail -25 demo.log; rm -rf "$work"' ERR
id=$(timeout 20 xdotool search --sync --onlyvisible --name '^JediTermFX$' |head -1)
xdotool windowactivate --sync "$id"
sleep 2
observe() {
    local mark=$1
    test "$(xdotool getactivewindow)" = "$id"
    xdotool type --delay 25 "echo $mark | tee $mark; pwd | tee -a $mark; stty size | tee -a $mark; echo \$\$ >> $mark"
    xdotool key Return
    for i in {1..50}; do
        if [[ -s $mark && $(wc -l < "$mark") = 4 ]]; then break; fi
        sleep .1
    done
    mapfile -t output < "$mark"
    test "${output[0]}" = "$mark"
    test "${output[1]}" = "$work"
    read -r rows cols <<< "${output[2]}"
    shell_pid=${output[3]}
    test "$(readlink "/proc/$shell_pid/exe")" = "$(readlink -f /bin/bash)"
    local offset
    offset=$(wc -c < demo.log)
    xdotool mousemove --window "$id" 24 12 click 1
    sleep .3
    xdotool key --delay 120 Down Down Down Return
    sleep .5
    tail -c "+$((offset+1))" demo.log | grep -F " - ${cols}x${rows}"
    echo "$mark cwd=OK rows=$rows columns=$cols"
    xdotool mousemove --window "$id" 130 145 click 1
}
observe first
before="$rows $cols"
xdotool windowsize --sync "$id" 960 620
sleep 1
observe second
test "$before" != "$rows $cols"
xdotool type 'exit'
xdotool key Return
wait "$app"
test ! -e "/proc/$shell_pid"
echo "Normal exit. Shell gone."
