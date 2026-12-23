#!/usr/bin/env bash
# Keep the tunnel in the foreground. Ctrl+C closes access on this Mac.
set -euo pipefail
echo 'После входа по SSH откройте http://127.0.0.1:13000 и выберите папку SmartMeal.'
echo 'Чтобы закрыть туннель, нажмите Ctrl+C.'
exec ssh -N -T -o StrictHostKeyChecking=yes -o ControlPath=none -o ForwardAgent=no \
    -o ExitOnForwardFailure=yes -o ServerAliveInterval=30 -o ServerAliveCountMax=3 \
    -L 127.0.0.1:13000:127.0.0.1:3000 smartmeal
