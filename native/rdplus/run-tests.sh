#!/usr/bin/env bash
# Runs the resolver's Rust tests the way RD+ requires: in a fresh network namespace that has only
# loopback, so no test can reach a real provider. Build first with the network, then run without it.
# Needs Linux, sudo (or root), `ip` and `setpriv`.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
[[ "$(uname -s)" == Linux ]] || { echo "RD+ native tests run on Linux only." >&2; exit 1; }
cargo fetch --locked
cargo test --locked --no-run
sudo=""; [[ "$(id -u)" -eq 0 ]] || sudo="sudo -E"
# sudo resets HOME, and rustup and cargo find their toolchain and fetched crates through it.
exec $sudo env "PATH=$PATH" "HOME=$HOME" "CARGO_HOME=${CARGO_HOME:-$HOME/.cargo}" "RUSTUP_HOME=${RUSTUP_HOME:-$HOME/.rustup}" RD_UID="$(id -u)" RD_GID="$(id -g)" unshare --net -- bash -euo pipefail -c '
  ip link set dev lo up
  # A fresh namespace must hold exactly loopback and no route out.
  [[ "$(ip -o link show | wc -l)" -eq 1 ]] && ip -o link show dev lo >/dev/null
  [[ -z "$(ip route show)" && -z "$(ip -6 route show default)" ]]
  exec setpriv --reuid="$RD_UID" --regid="$RD_GID" --clear-groups cargo test --offline --locked
'
