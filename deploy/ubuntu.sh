#!/usr/bin/env bash
# Invoked by setup-vps.sh on Ubuntu. No secrets in arguments.
set -euo pipefail
export PATH=/usr/sbin:/usr/bin:/sbin:/bin LC_ALL=C
umask 077
[[ $EUID = 0 && ${SUDO_USER:-} = sergey && ${2:-} =~ ^[0-9a-f]{24}$ ]] ||
    { echo 'Run deploy/setup-vps.sh on the Mac.' >&2; exit 1; }
# shellcheck source=/dev/null
. /etc/os-release
[[ $ID = ubuntu && ( $VERSION_ID = 24.04 || $VERSION_ID = 26.04 ) ]]
exec 9>/run/smartmeal-setup.lock
flock -n 9 || { echo 'Another setup is running.' >&2; exit 1; }
state=/run/smartmeal-setup-$2
timer=smartmeal-restore-$2
conf=/etc/ssh/sshd_config.d/00-smartmeal.conf

check_ssh() {
    local effective rule
    sshd -t
    effective=$(sshd -T)
    for rule in 'permitrootlogin no' 'authenticationmethods publickey' \
                'pubkeyauthentication yes' 'passwordauthentication no' 'kbdinteractiveauthentication no' \
                'allowtcpforwarding local' 'allowagentforwarding no' 'x11forwarding no' \
                'allowstreamlocalforwarding no' 'disableforwarding no'; do
        grep -Fqx "$rule" <<< "$effective" || { echo "Unexpected sshd setting: $rule" >&2; exit 1; }
    done
    [[ $(grep '^allowusers ' <<< "$effective") = 'allowusers sergey' &&
       $(grep '^permitopen ' <<< "$effective") = 'permitopen 127.0.0.1:3000 127.0.0.1:8080' ]] ||
        { echo 'Check AllowUsers and PermitOpen in sshd -T' >&2; exit 1; }
    grep -E '^(allowusers|permitrootlogin|passwordauthentication|authenticationmethods|permitopen|allowtcpforwarding|allowagentforwarding|allowstreamlocalforwarding|x11forwarding) ' <<< "$effective"
}

apply() {
    sshd -t
    systemctl is-active --quiet ssh.service
    [[ ! -e $conf && ! -L $conf ]] || { echo "Check existing $conf before setup." >&2; exit 1; }
    if [[ $1 = apply ]]; then
        if ! grep -qx 'ENABLED=no' /etc/ufw/ufw.conf || ! grep -qx 'IPV6=yes' /etc/default/ufw ||
           grep -q '^### tuple' /etc/ufw/user{,6}.rules; then
            echo 'Existing firewall settings. Check them manually before setup.' >&2
            exit 1
        fi
        [[ $(ufw status) = 'Status: inactive' ]]
    fi
    mkdir -m 700 "$state"
    if [[ $1 = apply ]]; then
        cp -a /etc/ufw "$state/ufw"
        cp -a /etc/default/ufw "$state/default-ufw"
    fi
    cat > "$state/config" <<'SSH'
AllowUsers sergey
AuthenticationMethods publickey
PubkeyAuthentication yes
PasswordAuthentication no
KbdInteractiveAuthentication no
PermitRootLogin no
AllowAgentForwarding no
X11Forwarding no
AllowTcpForwarding local
AllowStreamLocalForwarding no
PermitOpen 127.0.0.1:3000 127.0.0.1:8080
SSH
    cat > "$state/restore" <<'RESTORE'
set -u
exec 9>/run/smartmeal-setup.lock
flock 9
cd "$(dirname "$0")" || exit 1
[[ -f pending ]] || exit 0
conf=/etc/ssh/sshd_config.d/00-smartmeal.conf
if cmp -s config "$conf"; then
    mv "$conf" rolled-back.conf && /usr/sbin/sshd -t && systemctl reload ssh.service
fi
if [[ -d ufw ]]; then
    /usr/sbin/ufw --force disable
    cp -a ufw/. /etc/ufw/
    cp -a default-ufw /etc/default/ufw
fi
mv pending rolled-back
RESTORE
    touch "$state/pending"
    systemd-run --quiet --on-active=5m --timer-property=AccuracySec=1s --unit="$timer" \
        /bin/bash "$state/restore"
    systemctl is-active --quiet "$timer.timer"
    echo 'Автовозврат изменений запланирован через пять минут.'
    install -m 644 "$state/config" "$conf"
    check_ssh
    if [[ $1 = apply ]]; then
        ufw allow 22/tcp
        ufw allow 80/tcp
        ufw allow 443/tcp
        ufw default deny incoming
        ufw --force enable
        ufw status verbose
    fi
    systemctl reload ssh.service
}

confirm() {
    if [[ ! -f $state/pending ]] || ! cmp -s "$state/config" "$conf"; then
        echo 'No matching setup pending.' >&2
        exit 1
    fi
    systemctl is-active --quiet "$timer.timer"
    check_ssh
    systemctl is-active --quiet ssh.service
    if [[ -d $state/ufw ]]; then
        grep -qx 'Status: active' <<< "$(ufw status)"
    fi
    systemctl stop "$timer.timer"
    mv "$state/pending" "$state/confirmed"
    echo 'Второе подключение и sudo проверены. Автовозврат отменён.'
}

install_docker() {
    local package key source
    for package in docker.io docker-compose docker-compose-v2 docker-doc podman-docker containerd runc; do
        if dpkg-query -W -f='${Status}' "$package" 2>/dev/null | grep -q 'install ok installed'; then
            echo "Review conflicting package: $package" >&2
            exit 1
        fi
    done
    key=/etc/apt/keyrings/docker.asc
    source=/etc/apt/sources.list.d/docker.sources
    state=$state-docker
    mkdir -m 700 "$state"
    umask 022
    apt-get update
    apt-get install -y --no-remove ca-certificates curl jq openssl util-linux unattended-upgrades
    install -m 0755 -d /etc/apt/keyrings
    curl -fsSL --proto '=https' --proto-redir '=https' https://download.docker.com/linux/ubuntu/gpg -o "$state/docker.asc"
    cat > "$state/docker.sources" <<EOF
Types: deb
URIs: https://download.docker.com/linux/ubuntu
Suites: ${UBUNTU_CODENAME:-$VERSION_CODENAME}
Components: stable
Architectures: $(dpkg --print-architecture)
Signed-By: $key
EOF
    for file in "$source" "$key"; do
        if [[ -e $file ]] && ! cmp -s "$state/${file##*/}" "$file"; then
            echo "Existing file differs: $file" >&2
            exit 1
        fi
    done
    install -m 0644 "$state/docker.asc" "$key"
    install -m 0644 "$state/docker.sources" "$source"
    apt-get update
    apt-get install -y --no-remove docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
    systemctl enable --now docker
    docker version --format 'Docker Engine {{.Server.Version}}'
    docker compose version
    if [[ -f /run/reboot-required ]]; then echo 'Ubuntu рекомендует перезагрузку.'; fi
}

case $1 in
    apply|ssh-only) apply "$1" ;;
    confirm) confirm ;;
    docker) install_docker ;;
    *) exit 2 ;;
esac
