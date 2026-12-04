#!/usr/bin/env bash
# Connects a trader to a MiniExchange server: scripts/client.sh [host] [port]
set -euo pipefail

HOST="${1:-localhost}"
PORT="${2:-9000}"

connect() {
    if command -v rlwrap > /dev/null; then
        rlwrap nc -N "$HOST" "$PORT"    # arrow keys and command history
    else
        echo "Tip: install rlwrap for arrow keys and history (sudo apt install rlwrap)." >&2
        nc -N "$HOST" "$PORT"
    fi
}

if ! connect; then
    echo "Could not connect to MiniExchange at $HOST:$PORT. Is the server running? (make server)" >&2
    exit 1
fi
