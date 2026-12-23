#!/usr/bin/env bash
# Run interactively on the owner's Mac. Each sudo prompt comes from the VPS.
set -euo pipefail
cd "$(dirname "$0")"
old=
case ${1:-} in
    '') ;;
    --retire) old=${2:?Specify the old public .pub file} ;;
    --docker-only|--ssh-only) ;;
    *) echo "Usage: bash setup-vps.sh [--retire OLD.pub | --docker-only | --ssh-only]" >&2; exit 2 ;;
esac
cfg=$(ssh -G smartmeal 2>/dev/null)
field() { awk -v key="$1" '$1==key {print $2}' <<< "$cfg"; }
host=$(field hostname)
key=$(field identityfile)
key=${key/#\~/$HOME}
[[ $(field user) == sergey && $(field port) == 22 && $host != smartmeal &&
   $host =~ ^[a-zA-Z0-9][a-zA-Z0-9.-]*$ && $key != *$'\n'* && -s $key.pub ]] ||
    { echo 'Проверь Host smartmeal, User sergey, Port 22 и один IdentityFile в ~/.ssh/config.' >&2; exit 1; }
fingerprint=$(ssh-keygen -lf "$key.pub" | awk '{print $2}')
active=$(awk 'NR==1 && $1=="ssh-ed25519" {print $2}' "$key.pub")
[[ $active =~ ^[a-zA-Z0-9+/]{68}$ ]]
if [[ -n $old ]]; then
    [[ $old == *.pub && -s $old ]] || { echo 'Ожидался файл .pub' >&2; exit 1; }
    retired=$(awk 'NR==1 && $1=="ssh-ed25519" {print $2}' "$old")
    [[ $retired =~ ^[a-zA-Z0-9+/]{68}$ && $active != "$retired" ]] ||
        { echo 'Нельзя отозвать действующий ключ.' >&2; exit 1; }
    echo "После проверки входа будет отозван $(ssh-keygen -lf "$old" | awk '{print $2}')."
fi
echo "Сервер sergey@$host, ключ $fingerprint"
if ! ssh-add -l 2>/dev/null | grep -F "$fingerprint" >/dev/null; then
    echo "Для ssh-add введи парольную фразу действующего ключа на Mac."
    ssh-add -t 1h "$key"
fi
# No existing connection, password fallback, other identity or agent forwarding.
conn=(-F /dev/null -i "$key" -o IdentitiesOnly=yes -o BatchMode=yes
      -o PreferredAuthentications=publickey -o StrictHostKeyChecking=yes
      -o UpdateHostKeys=no -o ConnectTimeout=10 -o ForwardAgent=no
      -o ControlPath=none "sergey@$host")
ssh -T "${conn[@]}" 'test "$(id -un)" = sergey && id && hostname'
echo 'Вход по ключу из текущей сети проверен. Правила панели Contabo проверяются отдельно.'

# Quote the local script as one argument. stdin remains the user's terminal for sudo.
program=$(python3 -c 'import shlex, pathlib; print(shlex.quote(pathlib.Path("ubuntu.sh").read_text()))')
token=$(openssl rand -hex 12)
admin() {
    ssh -t "${conn[@]}" "sudo /bin/bash -c $program smartmeal '$1' '$token'"
}
if [[ ${1:-} == --docker-only ]]; then
    admin docker
    exit
fi
if [[ ${1:-} == --ssh-only ]]; then
    echo '1. Оставь исходное окно SSH открытым. Настраиваем только SSH для sergey. Введи пароль sudo.'
    admin ssh-only
else
    echo '1. Введи пароль sergey для sudo. Включаем вход по ключу и UFW. Оставь исходное окно SSH открытым.'
    admin apply
fi
echo '2. Новое подключение. Ещё раз введи пароль sergey для sudo в течение пяти минут.'
admin confirm
if [[ ${1:-} == --ssh-only ]]; then
    echo 'Вход по ключу и sudo проверены. UFW и Docker оставлены без изменений.'
    exit
fi
if [[ -n $old ]]; then
    ssh -T "${conn[@]}" "python3 - '$active' '$retired'" <<'KEYS'
from pathlib import Path
import os, sys, tempfile

current, old = [s.encode("ascii") for s in sys.argv[1:]]
auth = Path.home() / ".ssh/authorized_keys"
if auth.is_symlink() or not auth.is_file() or auth.stat().st_uid != os.getuid():
    raise SystemExit("Проверь владельца и тип authorized_keys.")
before = auth.read_bytes()
lines = before.splitlines(keepends=True)
def matches(line, key):
    return line.split()[:2] == [b"ssh-ed25519", key]
if not any(matches(line, current) for line in lines):
    raise SystemExit("Действующий ключ отсутствует. Оставляю прежние записи.")
after = b"".join(line for line in lines if not matches(line, old))
if after != before:
    with tempfile.NamedTemporaryFile(dir=auth.parent, prefix="keys.before-smartmeal.", delete=False) as save:
        save.write(before)
    with tempfile.NamedTemporaryFile(dir=auth.parent, delete=False) as new:
        new.write(after)
    try:
        if auth.read_bytes() != before:
            raise SystemExit("Файл изменился параллельно. Оставляю текущие записи.")
        os.replace(new.name, auth)
    finally:
        Path(new.name).unlink(missing_ok=True)
    print("Старый ключ исключён. Резервная копия на VPS", save.name)
KEYS
fi
ssh -T "${conn[@]}" 'echo "Вход по действующему ключу проверен."; ssh-keygen -lf ~/.ssh/authorized_keys'
echo '3. Введи пароль sergey для установки Docker и Compose.'
admin docker
