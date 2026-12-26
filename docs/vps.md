# SmartMeal на smartmeal.io

Целевая машина — Contabo Cloud VPS 8, Ubuntu Server 26.04 LTS x86_64. Подойдёт и 24.04 LTS. На новом VPS я бы выбрал 26.04 с [поддержкой до мая 2031 года](https://ubuntu.com/about/release-cycle). [Docker Engine поддерживает обе версии](https://docs.docker.com/engine/install/ubuntu/). Переустановка ОС удаляет данные. Следующие команды рассчитаны на пустой сервер.

## Что запустится

- [Серверный Compose](../compose.vps.yml) работает отдельно от проекта на Mac. Caddy получает и продлевает сертификат, Nginx раздаёт React и проксирует `/api/` и `/media/` на Spring Boot. PostgreSQL 17, Redis, Actuator и Prometheus доступны только контейнерам. Grafana и внутренний вход в веб-клиент привязаны к loopback.
- Публичный сайт допускает чтение каталога и регистрацию. Caddy закрывает `/api/v1/admin*` и `/actuator*`. Nginx ограничивает частоту запросов, в частности вход и регистрацию. Spring проверяет JWT и роль администратора. Доступ к ОС только по SSH с ключом владельца.
- [GitHub Actions](../.github/workflows/smartmeal.yml) проверяет PR и изменения в `main`. После успешной проверки `main` публикует два образа с SHA коммита в GHCR и только затем обновляет `smartmeal-app:main`. VPS каждые пять минут проверяет этот указатель. GitHub не получает SSH-ключ, пароли БД или доступ к Docker на VPS.
- В [тарифе Cloud VPS 8](https://docs.contabo.com/docs/servers-hosting/vps/) 8 разделяемых vCPU, 24 ГБ RAM и 300 ГБ SSD. Фактический диск проверьте в заказе и через `lsblk`. В [вариантах заказа](https://contabo.com/en-us/vps/) встречается и 150 ГБ NVMe. На пилоте 21.12.2026 максимум Spring был около 841 МиБ RAM и 1,13 ядра, PostgreSQL — 300 МиБ и 1,01 ядра. Это замер 12 витрин, без стресс-теста публичного сайта. БД около 793 МиБ, прогноз 43 101 обложки WebP около 5,5 ГиБ. Стартовый запас достаточен. Следить за дампами, старыми образами, логами и историей цен.
- [Пилот Wolt на Mac](wolt-analysis.md) завершён 23.12.2026. Рабочие расписания предназначены для одного VDS. На момент переноса были включены 12 витрин Wolt и прямой METRO. 23.12 миграция V25 расширила состав до 25 витрин Wolt и прямого METRO. В серверной копии сохранены история цен, очереди, итоги и снимки. История инфраструктурных метрик Prometheus начинается с запуска на VDS.

## 1. Вход и защита VPS

**На Mac** создайте отдельную пару ключей. Укажите парольную фразу и сохраните её в менеджере паролей. Если файл уже есть, сначала выясните, какой это ключ. В Contabo передавайте только содержимое файла с окончанием `.pub`. Настройте второй фактор в Contabo, Porkbun и GitHub, сохраните коды восстановления офлайн.

```bash
ssh-keygen -t ed25519 -a 100 -f ~/.ssh/smartmeal_contabo -C smartmeal-mac
cat ~/.ssh/smartmeal_contabo.pub
```

В [панели Contabo](https://help.contabo.com/en/support/solutions/articles/103000390430-firewall-what-is-it-and-how-does-it-protect-my-vps-vds-) откройте **Network Services → Firewalling**. Ниже правила для работы с одного Mac из дома, офиса и других сетей. Алиас `smartmeal` использует IPv4 сервера. Привязка только к рабочему адресу прервёт доступ из дома. [MAC-адрес ноутбука](https://community.cisco.com/t5/networking-knowledge-base/network-tables-mac-routing-arp/ta-p/4184148) остаётся в локальной сети.

| Входящий порт TCP | Source(s) | Назначение |
|---|---|---|
| 22 | Any IPv4 | SSH по ключу пользователя `sergey` после настройки ниже |
| 80 | Any | HTTP, проверка домена и редирект на HTTPS |
| 443 | Any | Публичный сайт |

Добавьте все три правила **до** привязки к VPS. Остальные входящие порты оставьте закрытыми. Сохраните доступ к панели и способ восстановления через Contabo. Сначала подтвердите вход по ключу и отключение паролей на сервере. Затем привяжите правила в **Active VPS/VDS** и проверьте `ssh smartmeal` в отдельном окне, по возможности повторите через мобильную точку доступа. Не меняйте правила панели во время проверки SSH с таймером возврата.

TCP 22 будет доступен для попыток соединения из интернета. SSH проверяет владение приватным ключом. Храните его на Mac под парольной фразой. Чтобы полностью закрыть публичный порт 22, можно позже настроить [OpenSSH через Tailscale](https://tailscale.com/docs/how-to/secure-ubuntu-server-with-ufw), ограничить доступ к порту устройством владельца и проверить новое подключение через частный адрес. Только после этого убирайте публичное правило SSH в UFW и Contabo. Порты сайта остаются доступными.

При создании VPS укажите публичный ключ, если панель предлагает эту опцию. В консоли сервера проверьте отпечаток `ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub` и сравните с первым приглашением SSH. Войдите по IP с выданной Contabo учётной записью, пока DNS ещё указывает на старый адрес. [Инструкция Contabo для первого входа](https://help.contabo.com/en/support/solutions/articles/103000271398-how-do-i-setup-a-ssh-connection-).

**На VPS** из консоли root или через `sudo -i` создайте отдельного пользователя. Задайте локальный пароль для sudo. У каждого пользователя свой список доверенных ключей. Вставьте в редактор отдельной строкой содержимое `smartmeal_contabo.pub` с Mac, сохранив существующие записи.

```bash
adduser sergey
usermod -aG sudo sergey
install -d -o sergey -g sergey -m 700 /home/sergey/.ssh
nano /home/sergey/.ssh/authorized_keys
chown sergey:sergey /home/sergey/.ssh/authorized_keys
chmod 600 /home/sergey/.ssh/authorized_keys
```

**На Mac** добавьте в `~/.ssh/config` запись, заменив `VPS_IP` адресом из панели. Оставьте первую сессию открытой.

```sshconfig
Host smartmeal
    HostName VPS_IP
    User sergey
    IdentityFile ~/.ssh/smartmeal_contabo
    IdentitiesOnly yes
    ForwardAgent no
```

Проверьте вход из второго терминала на Mac и права sudo одной командой.

```bash
ssh -t -o PreferredAuthentications=publickey smartmeal 'whoami && sudo whoami'
```

Ожидаются `sergey` и `root`. Для `Enter passphrase for key` нужна парольная фраза ключа на Mac, для `sudo` — пароль пользователя `sergey` на VPS.

- Если SSH отклоняет ключ, сравните отпечаток `ssh-keygen -lf ~/.ssh/smartmeal_contabo.pub` на Mac с выводом `ssh-keygen -lf /home/sergey/.ssh/authorized_keys` в открытой сессии root. Проверьте владельца и права файлов, затем журнал `journalctl -u ssh -n 30 --no-pager` на сервере.
- При `Bad passphrase` проверьте раскладку клавиатуры на Mac. Если фраза утрачена, [создайте новую пару ключей](https://man.openbsd.org/ssh-keygen.1) под другим именем. Установите новый публичный ключ через действующую сессию администратора. После проверки нового ключа обновите `IdentityFile` в `Host smartmeal` и используйте новое имя файла во всех командах. Проверьте вход и sudo во второй сессии до отзыва старого ключа.
- При `[sudo: authenticate] Password` нужен [пароль учётной записи Ubuntu](https://ubuntu.com/server/docs/how-to/security/user-management/), заданный командой `adduser sergey`. Если пароль забыт, до отключения входа root можно с Mac выполнить `ssh -t -o PreferredAuthentications=password root@smartmeal 'passwd sergey'`. Введите пароль root, затем дважды новый пароль sergey. Проверьте результат командой `ssh -t smartmeal 'sudo whoami'`. После отключения входа root используйте доступную административную сессию или консоль провайдера.

### Автоматическая настройка нового сервера

После проверки `sudo` оставьте подключение открытым. Скрипт рассчитан на свежую Ubuntu с установленным и выключенным UFW без пользовательских правил, вход по IPv4 на порт 22 и один ключ Ed25519 для `sergey` в профиле `smartmeal`. Сохраните парольную фразу и проверьте доступ к панели провайдера. Во втором окне **на Mac** из корня проекта запустите [настройку](../deploy/setup-vps.sh).

```bash
bash deploy/setup-vps.sh
```

Для одновременного отзыва прежнего ключа передайте `--retire` и путь к **старому** файлу `.pub`. Ключ для входа берётся из действующей записи `IdentityFile`. Скрипт проверяет свежие соединения без повторного использования предыдущих сессий SSH. При необходимости он добавит действующий ключ в агент на час.

1. Первый запрос `sudo` запускает [настройку Ubuntu](../deploy/ubuntu.sh). Она разрешает только вход `sergey` по ключу, ограничивает туннели адресами SmartMeal и Grafana и включает UFW для TCP 22, 80 и 443 без привязки к IP клиента.
2. При втором запросе в **новом** соединении введите пароль `sergey` в течение пяти минут. До подтверждения действует [таймер systemd](https://www.freedesktop.org/software/systemd/man/latest/systemd-run.html). При обрыве связи он вернёт исходные настройки SSH и UFW. Не перезагружайте VPS во время проверки. Дождитесь сообщения об отмене автовозврата. Если указан `--retire`, скрипт сохранит резервную копию `authorized_keys` в `~/.ssh/keys.before-smartmeal.*` на VPS и исключит только указанный прежний ключ в обычной записи Ed25519.
3. Третий запрос запускает установку Docker Engine и Compose из официального репозитория. При сбое только на этом этапе повторите `bash deploy/setup-vps.sh --docker-only`. Убедитесь, что видны обе версии. Скрипт не обновляет всю ОС, не перезагружает VPS и не запускает приложение.

После успеха проверьте вход через `ssh smartmeal`, на VPS выполните `sudo ufw status verbose` и установите обновления ОС через `sudo apt update` и `sudo apt upgrade`. После необходимой перезагрузки перепроверьте вход, Docker и внешний firewall. Продолжайте с раздела 3.

### Настройка только SSH

Для сервера с уже настроенными UFW и Docker используйте отдельный режим. Он подходит, если единственный пользователь SSH — `sergey`, вход по ключу из профиля `smartmeal` работает, а файл `/etc/ssh/sshd_config.d/00-smartmeal.conf` ещё не создан. Текущую сессию оставьте открытой. Во втором окне **на Mac** из корня проекта выполните

```bash
bash deploy/setup-vps.sh --ssh-only
```

Скрипт добавляет настройки из следующего раздела. Он отключает X11, проброс агента, Unix-сокетов и обратные TCP-туннели. Для локальных TCP-туннелей разрешены только `127.0.0.1:3000` и `127.0.0.1:8080`. Используйте в командах туннелей именно эти адреса. Файлы ключей, правила UFW, Docker и контейнеры сохраняются.

Дважды введите пароль sudo в терминале. Второй запрос проверяет новое подключение. После сообщения об отмене автовозврата проверьте `ssh smartmeal` в отдельном окне. При обрыве связи до подтверждения оставьте исходную сессию открытой и дождитесь пятиминутного таймера. Он уберёт добавленный файл, если его содержимое не менялось, и перечитает конфигурацию SSH. Не перезагружайте VPS до завершения проверки.

### Настройка SSH вручную

Если выбран ручной путь, после успешной проверки откройте с Mac `ssh smartmeal` и выполните следующие команды **на VPS** под пользователем `sergey`.

```bash
sudo tee /etc/ssh/sshd_config.d/00-smartmeal.conf >/dev/null <<'EOF'
AllowUsers sergey
PubkeyAuthentication yes
AuthenticationMethods publickey
PasswordAuthentication no
KbdInteractiveAuthentication no
PermitRootLogin no
AllowAgentForwarding no
X11Forwarding no
AllowTcpForwarding local
AllowStreamLocalForwarding no
PermitOpen 127.0.0.1:3000 127.0.0.1:8080
EOF
sudo sshd -t && sudo sshd -T | grep -E '^(allowusers|authenticationmethods|permitrootlogin|passwordauthentication|kbdinteractiveauthentication|allowagentforwarding|allowtcpforwarding|allowstreamlocalforwarding|x11forwarding|permitopen) '
```

Убедитесь, что вывод соответствует файлу, затем выполните `sudo systemctl reload ssh` и снова войдите в отдельном терминале. Проверьте sudo. Только теперь закрывайте исходное соединение. [OpenSSH в Ubuntu](https://ubuntu.com/server/docs/how-to/security/openssh-server/) использует первое значение параметра, поэтому проверка фактических настроек важна.

## 2. Системные пакеты вручную

**На VPS** установите обновления и Docker из [официального репозитория](https://docs.docker.com/engine/install/ubuntu/). Java, Node.js, Gradle и PostgreSQL на хосте не требуются.

```bash
sudo apt update
sudo apt upgrade
sudo apt install ca-certificates curl jq openssl util-linux ufw unattended-upgrades
sudo ufw default deny incoming
sudo ufw allow 22/tcp
sudo ufw allow 80/tcp
sudo ufw allow 443/tcp
sudo ufw enable
sudo ufw status verbose
sudo install -m 0755 -d /etc/apt/keyrings
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
sudo chmod a+r /etc/apt/keyrings/docker.asc
sudo tee /etc/apt/sources.list.d/docker.sources >/dev/null <<EOF
Types: deb
URIs: https://download.docker.com/linux/ubuntu
Suites: $(. /etc/os-release && echo "$VERSION_CODENAME")
Components: $(dpkg --print-architecture)
Signed-By: /etc/apt/keyrings/docker.asc
EOF
sudo apt update
sudo apt install docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo systemctl enable --now docker
sudo docker version
sudo docker compose version
lsblk
df -h /
```

Используйте актуальный Docker Engine 28+ и Compose с поддержкой `!override`. Опубликованные порты Docker могут [обходить UFW](https://docs.docker.com/engine/install/ubuntu/). Оставьте включённым внешний firewall Contabo. Используйте `sudo docker`, поскольку [группа docker даёт права уровня root](https://docs.docker.com/engine/install/linux-postinstall/). Если ОС требует перезагрузки, выполните её до переноса данных и перепроверьте вход.

## 3. Сборка и доставка

1. В GitHub включите Actions, защитите `main` от принудительной перезаписи, настройте слияние через PR с обязательной проверкой `verify`. Правки workflow, Dockerfile и миграций проверяйте до слияния. Код из `main` получит доступ к данным приложения после деплоя.
2. После первого слияния проверьте успешные `verify` и `publish` и наличие пакетов `smartmeal-app` и `smartmeal-web`. Оставьте пакеты приватными. Для публикации используется временный `GITHUB_TOKEN` с правом `packages: write` только у задания публикации.
3. Для скачивания на сервере создайте отдельный [GitHub PAT classic](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry) только с `read:packages` и сроком действия. Для минимальных прав можно дать отдельной учётной записи доступ только к этим двум пакетам. На VPS выполните `sudo docker login ghcr.io -u AlekseevSergey93` и введите токен в приглашении пароля. Не вставляйте его в команду, чат или репозиторий. Без хранилища учётных данных [Docker сохраняет токен в конфигурации](https://docs.docker.com/reference/cli/docker/login/), поэтому ограничьте доступ к `/root/.docker` и запланируйте ротацию.

**На Mac** после слияния используйте проверенный коммит из `main`. Передавайте только файлы развёртывания. Не копируйте рабочую директорию, локальный `.env`, ключи или каталог Docker.

```bash
git fetch origin main
release=$(git rev-parse origin/main)
mkdir -p data
git archive --format=tar.gz -o data/smartmeal-deploy.tar.gz "$release" \
  compose.vps.yml docker-compose.monitoring.yml deploy monitoring
ssh smartmeal 'mkdir -m 700 -p ~/transfer'
scp data/smartmeal-deploy.tar.gz smartmeal:transfer/
```

Для первой установки выберите один из двух способов.

**С Mac** запустите [инициализацию VPS](../deploy/init-vps.sh) в том же терминале. В новом терминале вместо `"$release"` передайте SHA коммита, из которого создавался архив.

```bash
bash deploy/init-vps.sh "$release"
```

Пароль пользователя `sergey` введите в приглашении sudo на VPS. Скрипт сверит SHA-256 копии архива с архивом из Git на Mac, покажет параметры SSH, UFW и версии Docker. При наличии файлов в `/opt/smartmeal`, контейнеров проекта или томов PostgreSQL и Redis установка прервётся. На чистом сервере скрипт создаст секреты со стандартными настройками, проверит Compose и запустит только PostgreSQL и Redis. Успешная проверка выводит `smart_meal|smart_meal`, `PONG` и статус `healthy` у обоих сервисов. Перед переносом проверьте параметры из таблицы ниже.

**Вручную на VPS** разверните проверенный архив в пустом каталоге, принадлежащем root. Запускайте команды управления из `/opt/smartmeal`.

```bash
sudo install -d -o root -g root -m 755 /opt/smartmeal
cd /opt/smartmeal
sudo tar --no-same-owner -xzf ~/transfer/smartmeal-deploy.tar.gz
sudo bash deploy/init.sh
sudoedit /opt/smartmeal/.env
sudo bash deploy/sm.sh compose config --quiet
sudo bash deploy/sm.sh compose up -d --wait postgres redis
```

Если загрузка образов или запуск прервались после создания `.env`, сначала проверьте `sudo bash deploy/sm.sh compose ps -a` в `/opt/smartmeal`. После устранения причины повторите проверку Compose и запуск двух сервисов. Сохраните существующие секреты и тома.

### Переменные и секреты

| Параметр | Действие |
|---|---|
| `SMARTMEAL_DOMAIN` | `smartmeal.io`, без протокола и пути. |
| `SMARTMEAL_REGISTRY` | `ghcr.io/alekseevsergey93/smartmeal`, к имени добавляются `-app` и `-web`. |
| `POSTGRES_PASSWORD`, `SMARTMEAL_DB_PASSWORD` | Генерируются отдельно при установке. Бэкенд использует обычную роль `smart_meal`. Для смены пароля существующей базы нужна также смена пароля роли. |
| `SMARTMEAL_JWT_SECRET` | Генерируется один раз. Сохранить при обновлениях. На новом сервере старые access-токены потеряют силу. |
| `SMARTMEAL_ADMIN_EMAILS` | Изначально пусто. Назначать только после проверки, что соответствующая учётная запись принадлежит владельцу. |
| `SMARTMEAL_WEB_PORT`, `SMARTMEAL_GRAFANA_PORT` | `8080` и `3000` на 127.0.0.1. При изменении скорректировать SSH PermitOpen и туннель. |
| `SMARTMEAL_WOLT_SCHEDULING_ENABLED`, `SMARTMEAL_PRICING_CRON`, `SMARTMEAL_PRICING_CLEANUPCRON` | Изначально `false`, `-` и `-` до переключения с Mac. |
| `FDC_API_KEY` | Для импорта USDA заменить `DEMO_KEY` личным ключом. |
| `SMARTMEAL_TELEGRAM_CHAT_ID` | Необязательно. [Настройка оповещений](monitoring.md#telegram) использует также `.secrets/telegram_bot_token`. |

Храните `.env` с правами 600 и `.secrets` с правами 700. Полный вывод `compose config` содержит секреты. В репозитории и в логах его быть не должно. `SMARTMEAL_RELEASE` берётся из `data/release` после успешного запуска. Используйте обёртку `deploy/sm.sh compose`, иначе Compose не узнает версию.

## 4. Перенос базы и обложек

### Первый запуск с чистой регистрацией

Для перехода 23.12.2026 выбран этот вариант. Локальный пилот и сборщик остановлены. Полная копия БД с тестовыми данными осталась на Mac. В архив для VDS вошли дамп без строк 16 пользовательских таблиц, обложки, их SHA-256, контрольные количества строк и файл `SHA256SUMS`. На этапе подготовки проверено, что в `event_publication` только завершённые события изменения цен. Временное восстановление показало ноль аккаунтов, профилей и сессий. Имена и хеши зафиксированы в [плане](../task.md#развёртывание-smartmealio-сквозная-задача).

Первый запуск завершён 23.12.2026. Команда ниже приведена для истории. На работающем VDS её повторять не нужно. После запуска и сверки архива на Mac временная копия `~/transfer/smartmeal-<SHA256>.tar` удалена с VDS. Для штатных обновлений используется таймер из раздела 7.

```bash
bash deploy/launch-vps.sh data/vds-20261223-hhur2l40/release.tar 0da419b
```

[Скрипт на Mac](../deploy/launch-vps.sh) сверяет выпуск и локальную копию архива, проверяет остановку контейнера приложения и открывает SSH. Пароль sudo вводите только в терминале. [Скрипт первого запуска](../deploy/first-start.sh) сверяет хеш архива, проверяет пустую БД, восстанавливает её одной транзакцией, проверяет все таблицы и файлы, затем запускает приложение и мониторинг. До открытия сайта проверяются доступность каталога и обложки, отсутствие аккаунтов SmartMeal, единственная учётная запись Grafana, шесть дашбордов, источники и правила. После включения расписаний и ежедневного копирования Caddy получает сертификат. Успешная проверка HTTPS позволяет включить таймер обновления.

При `SMARTMEAL READY` перейдите к проверке сайта извне и входу в Grafana. Повторять ручное развёртывание из разделов 4–7 не нужно. Если появился `Failed at`, сохраните название этапа и последние строки без секретов. Проверьте `cd /opt/smartmeal && sudo bash deploy/sm.sh compose --profile public ps -a`. Скрипт сохраняет отметку `data/initial-catalog` после восстановления и отказывается перезаписывать непустую базу. При сбое HTTPS расписания цен уже могут работать. Прежде чем возвращаться на Mac, проверьте состояние приложения на VDS.

### Ручной перенос полной базы с аккаунтами

Ниже приведён отдельный сценарий для восстановления всей БД. Полученный таким способом дамп содержит персональные данные и сессии. Для первой публичной регистрации выбран очищенный архив из предыдущего раздела.

Выберите дневное окно. Пока идёт тестовый запуск на VPS, не включайте там расписание. Перед **финальным** снимком завершите локальные импорты и остановите все процессы, которые пишут в исходную БД. Для текущего [стенда анализа](wolt-analysis.md) после завершения пилота на Mac выполните из корня проекта следующий блок. Первая команда останавливает только локальное приложение. PostgreSQL продолжает работать.

```bash
docker compose -f docker-compose.yml -f docker-compose.monitoring.yml -f monitoring/compose.analysis.yml stop application
```

Создайте свежий снимок, проверьте его и передайте через SSH. Фотографии находятся вне БД, поэтому у них отдельный архив. Снимок содержит пользовательские данные.

```bash
(
  set -e
  umask 077
  transfer=$(mktemp -d "$PWD/data/transfer.XXXXXX")
  echo "$transfer"
  docker compose exec -T postgres pg_dump -U smart_meal -d smart_meal -Fc --no-acl > "$transfer/db.dump"
  docker compose exec -T postgres pg_restore --list < "$transfer/db.dump" >/dev/null
  docker compose exec -T postgres psql -XAt -U smart_meal -d smart_meal -c \
    'SELECT count(*), count(image_path), (SELECT count(*) FROM recipe_ingredient), (SELECT count(*) FROM recipe_step) FROM recipe' > "$transfer/counts"
  COPYFILE_DISABLE=1 tar -C application/data/images -cf "$transfer/images.tar" .
  cd "$transfer"
  shasum -a 256 db.dump images.tar counts > SHA256SUMS
  scp db.dump images.tar counts SHA256SUMS smartmeal:transfer/
)
```

**На VPS** продолжайте только при совпадении контрольных сумм. Восстанавливайте в пустую `smart_meal` до первого запуска Spring. Если БД уже использовалась для репетиции, создайте отдельную чистую установку для финального переноса. Не очищайте рабочий том.

```bash
cd /opt/smartmeal
(
  set -e
  (cd ~/transfer && sha256sum -c SHA256SUMS)
  sudo bash deploy/sm.sh compose exec -T postgres pg_restore \
    --exit-on-error --single-transaction --no-owner --no-acl \
    -U smart_meal -d smart_meal < ~/transfer/db.dump
  sudo tar --no-same-owner -xf ~/transfer/images.tar -C data/images
  sudo chown -R 10001:10001 data/images
  sudo bash deploy/sm.sh compose exec -T postgres psql -XAt -U smart_meal -d smart_meal -c \
    'SELECT count(*), count(image_path), (SELECT count(*) FROM recipe_ingredient), (SELECT count(*) FROM recipe_step) FROM recipe' | diff -u ~/transfer/counts -
  sudo bash deploy/sm.sh compose exec -T postgres psql -XAt -U smart_meal -d smart_meal -c \
    'SELECT image_path FROM recipe WHERE image_path IS NOT NULL' > ~/transfer/paths
  sudo bash -ec 'while IFS= read -r path; do test -s "data/images/$path" || { echo "Missing: $path"; exit 1; }; done' < ~/transfer/paths
)
```

Отсутствие отличий и код завершения 0 означают, что счётчики совпали и файлы найдены. На 21.12.2026 контрольные значения — `57803|406|500817|347571`. В локальной репетиции [pg_restore](https://www.postgresql.org/docs/17/app-pgrestore.html) восстановил эти данные под `smart_meal` без прав суперпользователя. Роль Grafana создаётся отдельно. Redis заполнится заново, история Grafana и Prometheus с Mac в этот перенос не входит.

## 5. Первый запуск без публичного трафика

```bash
cd /opt/smartmeal
sudo bash deploy/sm.sh deploy
sudo bash deploy/sm.sh compose up -d node-exporter grafana
sudo bash deploy/sm.sh compose ps -a
sudo bash deploy/sm.sh compose logs --tail 60 application
```

Дождитесь успешного статуса `application` и `web`. У `monitoring-role` штатный результат — `Exited (0)`. Для проверки с Mac откройте туннель. Сохраните его открытым на время работы.

```bash
ssh -N -o ExitOnForwardFailure=yes -L 127.0.0.1:18080:127.0.0.1:8080 -L 127.0.0.1:13000:127.0.0.1:3000 smartmeal
```

Откройте [SmartMeal](http://localhost:18080) и [Grafana](http://localhost:13000). Пароль Grafana для пользователя `admin` на сервере в `.secrets/grafana_password`. Для локального HTTP через туннель используйте браузер с поддержкой Secure cookie на localhost. Проверьте авторизацию, карточки с фото, создание меню, расчёт цен и дашборды. Через туннель доступна и модерация. Если локальный сайт тоже открыт на localhost, используйте отдельный профиль браузера, поскольку cookie не разделены по портам.

Перед публикацией проверьте перенесённые учётные записи, доступные пароли и активные сессии. Смена JWT-секрета сама по себе не отзывает refresh-токены из БД. Обработайте тестовые записи и старые сессии до открытия регистрации. В проекте роль администратора выдаётся по email. Сначала войдите в свой аккаунт через туннель, затем внесите проверенный адрес в `SMARTMEAL_ADMIN_EMAILS` и перезапустите приложение. Если есть сомнение, оставьте список пустым. Для публичного проекта отдельно проверьте права публикации текстов и фото и порядок обработки данных пользователей.

### Доступ владельца к Grafana после запуска

В личном терминале Mac один раз посмотрите начальный пароль и сохраните его в менеджере паролей. Не передавайте содержимое файла в чат. При последующей смене пароля в Grafana файл содержит только исходный пароль.

```bash
ssh -t smartmeal 'sudo cat /opt/smartmeal/.secrets/grafana_password'
```

Для просмотра метрик откройте [локальный SSH-туннель](https://man.openbsd.org/ssh#L) из корня проекта на Mac.

```bash
bash deploy/grafana.sh
```

Оставьте терминал открытым, перейдите в [Grafana](http://127.0.0.1:13000) под логином `admin` и откройте папку SmartMeal. Закройте туннель с помощью `Ctrl+C`. На обеих машинах порт слушает только [loopback](https://docs.docker.com/engine/network/port-publishing/). В Grafana отключены [анонимный доступ](https://grafana.com/docs/grafana/latest/setup-grafana/configure-access/configure-authentication/anonymous-auth/) и [самостоятельная регистрация](https://grafana.com/docs/grafana/latest/setup-grafana/configure-grafana/#allow_sign_up). Регистрация на smartmeal.io не даёт прав в Grafana. Не открывайте порт 3000 в firewall и не добавляйте маршрут к Grafana в Caddy.

## 6. DNS и HTTPS

22.12.2026 все четыре NS Porkbun и публичные резолверы Google и Cloudflare уже возвращали единственную A-запись VPS для `smartmeal.io`. Перед включением Caddy проверьте актуальные ответы. Если адрес верный, повторно менять DNS не нужно.

1. В [Porkbun → DNS Records](https://kb.porkbun.com/article/54-how-to-add-dns-records-on-porkbun) укажите для корня (пустой Host) A с IPv4 из панели Contabo. Уберите конфликтующие адреса старого хостинга или парковки. AAAA задавайте только при рабочем IPv6 на этом VPS. Не меняйте MX, TXT и записи других сервисов. Эта конфигурация обслуживает только `smartmeal.io`.
2. С Mac проверьте `dig +short smartmeal.io A` и `dig +short smartmeal.io AAAA`. Дождитесь, пока все возвращаемые адреса будут вести на нужный сервер. Проверьте доступность TCP 80/443 в Contabo.
3. На VPS включите публичный профиль. [Caddy](https://caddyserver.com/docs/automatic-https) запрашивает сертификат, перенаправляет HTTP на HTTPS и хранит ключи в отдельном томе.

```bash
sudo bash deploy/sm.sh compose up -d --no-deps caddy
sudo bash deploy/sm.sh compose logs --tail 60 caddy
```

С Mac проверьте редирект, валидность сертификата, ответ API и закрытый административный путь. Ожидаемые результаты — редирект на HTTPS, JSON с рецептами и HTTP 404. При ошибках проверьте DNS, IPv6, правила firewall и журнал Caddy.

```bash
curl -I http://smartmeal.io
curl -fsS 'https://smartmeal.io/api/v1/recipes?size=1'
curl -sS -o /dev/null -w '%{http_code}\n' https://smartmeal.io/api/v1/admin/test
```

## 7. Переключение ночных задач и CI/CD

Убедитесь, что локальная ночная очередь остановлена. У Mac и VPS разные копии базы, поэтому блокировки PostgreSQL между ними не работают. Для локальной разработки в текущих исходниках и Compose по умолчанию заданы `SMARTMEAL_WOLT_SCHEDULING_ENABLED=false`, `SMARTMEAL_PRICING_CRON=-` и `SMARTMEAL_PRICING_CLEANUPCRON=-`. Проверьте переменные старых сборок, профилей IDE и контейнеров, прежде чем запускать их параллельно с VPS.

На VPS измените три строки в `/opt/smartmeal/.env`. Время определяется приложением в `Asia/Nicosia`.

```dotenv
SMARTMEAL_WOLT_SCHEDULING_ENABLED=true
SMARTMEAL_PRICING_CRON="0 0 4 * * *"
SMARTMEAL_PRICING_CLEANUPCRON="0 45 6 * * *"
```

Примените изменения днём. После проверки снимка, туннеля и сайта включите таймеры.

```bash
cd /opt/smartmeal
sudo bash deploy/sm.sh compose up -d --wait --no-deps application
sudo bash deploy/check.sh 8080
sudo install -m 644 deploy/smartmeal@.service deploy/smartmeal-*.timer /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now smartmeal-backup.timer smartmeal-auto.timer
sudo systemctl list-timers 'smartmeal*'
sudo journalctl -u smartmeal@auto.service -n 40
```

При следующем слиянии в `main` сервер получит проверенные образы. Обновляются только `application` и `web`. Изменения Compose, конфигурации Caddy, таймеров, секретов и серверных скриптов переносятся отдельно после проверки владельцем. Возможен краткий перерыв при замене контейнеров. Автообновления разрешены с 07:00 до 22:59 по Кипру. Занятый импортом сервер пропустит проверку и повторит её позже. После первой ночи проверьте [итоги Wolt](monitoring.md), METRO, срок хранения и доступность источников с IP дата-центра. При 403 или 429 проверьте условия доступа и действующие паузы.

### Проверка первой ночи на VDS

База содержит и результаты пилота на Mac. Для первого полного цикла сервера выберите **24 декабря 2026 года по Кипру**. На дашборде Grafana «Итоги ночи» сверьте план с БД. [За 24–26 декабря](wolt-analysis.md#первые-ночи-на-vds) каждый план уже включал 25 витрин Wolt. До 06:30 возможны повторы и промежуточные статусы. Если последняя доступная дата осталась 22 декабря, проверьте предупреждение о пропущенном запуске. Успех прямого METRO в 04:00 проверяется отдельно на дашборде «Магазины». При ошибках проверьте «Ошибки» и «Сеть и сервер».

После 08:15 проверьте последний запуск ежедневного резервирования и таймер обновления. Команды на VDS работают без доступа к паролям приложения.

```bash
systemctl list-timers --all 'smartmeal*'
systemctl show smartmeal@backup.service smartmeal@auto.service \
  -p Id -p Result -p ExecMainStatus -p ExecMainStartTimestamp -p ExecMainExitTimestamp
```

Для успешного результата нужны дата запуска, время завершения и код 0. При первой проверке до запуска таймера значение `Result=success` возможно с пустым временем старта. Оно само по себе не подтверждает создание копии.

## Долгие операции

Запускайте одноразовый импорт под systemd, чтобы закрытие SSH и выключение Mac не оборвали работу. Для первого прогона подойдёт отчёт без загрузки фотографий и изменения рецептов.

```bash
sudo systemd-run --unit=smartmeal-import --collect --working-directory=/opt/smartmeal \
  /bin/bash deploy/sm.sh import MATCHING_REPORT
sudo journalctl -fu smartmeal-import
```

Отчёты будут в `data/reports`, фотографии — в `data/images`. `Ctrl+C` прекращает просмотр журнала. У импортёра выключены Flyway, повторная публикация событий при запуске и расписания цен. Доступ к файлам изображений у приложения только на чтение. В случае перезагрузки VPS проверьте прогресс и повторно запустите подходящую стадию.

В выпуске `41b5ef6` переводчик для новых текстов остаётся заглушкой. Переводы на Mac требуют отдельного переноса в БД VDS, см. [фазу 23.1](../task.md#231-английский).

## Обложки рецептов

Основная очередь завершена 25.12.2026. Состояние на 26.12 — `BULK/DONE`, 43 080 готовых обложек, 21 ошибка, таймер отключён. Перед повторным запуском проверьте `data/reports/images-errors.csv`. Ниже описана первичная установка.

После слияния в `main` дождитесь успешной публикации образов и обновления VDS. Таймер автодеплоя проверяет обновления каждые пять минут с 07:00 до 22:59 по Кипру. Он обновляет приложение и сайт. Установка systemd и конфигурации Grafana требует отдельного входа владельца.

**Один раз на Mac из корня проекта** с файлом [launch-images.sh](../deploy/launch-images.sh) выполните команду ниже. При запросе введите парольную фразу SSH и пароль sudo в терминале.

```bash
bash deploy/launch-images.sh
```

[Установщик](../deploy/install-images.sh) берёт файлы из `origin/main`, проверяет выпуск и наличие миграции, выводит счётчики БД и свободное место, создаёт резервную копию БД. Затем обновляет правила и дашборд, перезапускает Grafana, проверяет четыре новых правила и включает `smartmeal-images.timer`. Сообщение `Timer enabled` означает, что терминал можно закрыть. Если сервер ещё на старом образе, дождитесь выкладки и повторите команду. Повторная установка сохраняет состояние очереди.

1. `LOCAL` обрабатывает имеющиеся файлы. Готовые WebP проверяются без сжатия. Для остальных используется качество 80 с сохранением разрешения. Обложки проверяются по байтам через внутренний адрес сайта `/media/` до смены пути. После фиксации в БД удаляются только заменённые файлы без ссылок. Исходный архив на Mac остаётся доступен для восстановления прежнего снимка.
2. `PILOT` проверяет через сайт первые 100 успешных новых обложек. При более чем пяти ошибках или отложенных повторах на этом этапе массовая загрузка приостанавливается. Десять неудач подряд останавливают любую серверную партию.
3. `BULK` обрабатывает до 500 обложек за раз. Ограничения на файл составляют 16 МиБ и 20 млн пикселей. Загруженные исходники обрабатываются в памяти. На диске остаются WebP. Фото шагов отключены. Рецепты без источника имеют статус `NO_SOURCE` и в процент готовности не входят.

Один запрос за раз, задержка 1–3 секунды плюс до 500 мс. При 429 импортёр сохраняет `Retry-After`, завершает партию и освобождает блокировку деплоя. Третий подряд 429 или 401/402/403 переводят процесс в `BLOCKED` до проверки оператором. При временной сетевой ошибке возможны до трёх HTTP-попыток за проход, затем два повтора задания с интервалами 10 и 20 минут. Некорректные изображения и постоянные ошибки попадают в отчёт.

Следующий запуск планируется через 90 секунд после предыдущего. Между партиями автодеплой может применить обновление. После перезагрузки таймер продолжает очередь. Нормальное завершение `DONE` означает, что очередь исчерпана. Проверьте столбцы `failed` и `ready`, а также отчёт об ошибках. Перед завершением проверяются пути готовых обложек на диске. Таймер отключается автоматически.

**Прогресс на Mac** доступен после `bash deploy/grafana.sh` на [дашборде «Обложки рецептов»](http://127.0.0.1:13000/d/sm-images). Закрытие туннеля не влияет на обработку. [Telegram](monitoring.md#telegram) работает с уже настроенным ботом. Установщик выводит состояние маршрута. Токен бота и ID чата для импорта не нужны.

**На VDS** из `/opt/smartmeal` состояние и журнал доступны командами ниже.

```bash
sudo bash deploy/images.sh status
sudo journalctl -fu smartmeal-images.service
```

Чтобы остановить следующие партии, выполните `sudo bash deploy/images.sh pause`. Дождитесь окончания текущей партии. Для продолжения после паузы или устранения причины блокировки выполните `sudo bash deploy/images.sh resume`. Для повторной обработки `FAILED` после исправления причины используйте `sudo bash deploy/images.sh retry`. Срок ограничения источника сохраняется. При `BLOCKED` проверьте доступность и условия источника до возобновления.

Сводка и проблемные URL обновляются после каждой успешной партии в `data/reports/images-summary.csv` и `data/reports/images-errors.csv`. Сохраняйте вместе дамп БД и соответствующий каталог WebP при остановленной очереди. Дамп до конвертации ссылается на прежние пути.

## Подбор обложек для рецептов без фото

Дополнительный поиск остановлен 25.12.2026. На 26.12 таймер отключён, очередь и 20 готовых WebP сохранены. Модель Qwen и образ Ollama удалены. Для возобновления потребуется повторная установка обработчика с моделью.

[Установщик](../deploy/launch-cover-search.sh) отправляет на VDS только файлы обработчика из текущего коммита. На Mac в корне проекта откройте нужную ветку, проверьте `git log -1` и выполните

```bash
bash deploy/launch-cover-search.sh
```

Для входа нужен настроенный профиль SSH `smartmeal`. Введите парольную фразу ключа и пароль sudo в Terminal. До сообщения `COVER_SEARCH_STARTED` оставьте окно открытым. Скрипт ждёт завершения текущей партии импорта, создаёт резервную копию БД, применяет повторяемую схему V27 и запускает отдельный таймер. Проброс порта 5432, доступ к паролям PostgreSQL с Mac и постоянно открытый SSH не требуются. Повтор установки сохраняет очередь и решения. Для отображения фото в API с указанием авторства нужен выпуск приложения и сайта с V27. До выпуска обработчик уже может сохранять WebP и результаты в рабочую БД.

Обработчик получает все видимые рецепты без файла и исходного URL. Дубли и скрытые карточки исключены. Сначала загружаются вручную одобренные фотографии с проверкой состава, шагов, версии файла, автора и лицензии. Остальные задания выполняются в порядке каталога. Установщик использует локальную [Qwen3-VL 2B](https://ollama.com/library/qwen3-vl:2b-instruct) в изолированной сети Docker. Для модели отведено до трёх ядер и 6 ГиБ. Первоначальная загрузка модели занимает около 1,9 ГБ дополнительно к образам. Обработчику выделено одно ядро. Пароль роли `smartmeal_cover` хранится в `.secrets/cover_db` на VDS. Ей разрешены чтение представлений входных данных и запись в две таблицы очереди и пауз.

Поиск использует название, описание, ингредиенты и шаги. Вовне отправляются короткие запросы на русском и английском. Используются [Commons](https://commons.wikimedia.org/wiki/Commons:Reusing_content_outside_Wikimedia), связанные статьи Wikipedia и, при наличии квоты, [Openverse](https://docs.openverse.org/terms_of_service) по коллекции Wikimedia. Участие Openverse в поиске не означает одобрения SmartMeal этим сервисом. Загружаются только проверенные файлы Wikimedia с лицензиями CC0, CC BY и CC BY-SA. Для CC BY-SA сохраняйте лицензию изображения, в том числе при публикации изменённой версии. Фото показывается как пример подачи. При появлении исходной ссылки или изменении состава, описания, названия или шагов прежний пример автоматически исчезает из выдачи. Платная генерация и повторный сбор с «Еды» в этом процессе отключены.

Оригиналы и миниатюры обрабатываются в памяти. В `data/images/commons` остаются только WebP. После проверки через `/media/` в `catalog_cover_search` сохраняются путь, размер, источник, лицензия и автор. База и каталог фотографий должны входить в резервную копию вместе. Для восстановления на новом сервере после развёртывания приложения повторите установку обработчика для восстановления роли и таймера.

На Mac запустите `bash deploy/grafana.sh` и откройте [Подбор обложек рецептов](http://127.0.0.1:13000/d/sm-cover-search). Счётчик «Ожидают запуска» уменьшается при выборе нового или одобренного рецепта. Таблица «Очередь подбора сейчас» показывает полный объём очереди, активные задания, повторы и автоматические публикации. В остаток входят все незавершённые задания. Прогноз рассчитывается по завершённым заданиям за последний час. Время проверки текущего рецепта видно в таблице «Что обрабатывается сейчас».

При перегрузке полнотекстового поиска Commons обработчик проверяет имена файлов, категории и статьи. Пустой результат при недоступном поиске отправляется в `RETRY` на два часа. При наличии новых заданий и повторов, срок которых наступил, обработчик выбирает один повтор на три новых задания. Одобренные и прерванные задания сохраняют приоритет. Запрос модели ограничен пятью минутами. Для проверки запрашивается миниатюра до 250 × 250, при публикации конвертируется полноразмерный файл.

На VDS доступны команды

```bash
cd /opt/smartmeal
sudo bash deploy/cover-search.sh status
sudo journalctl -fu smartmeal-cover-search.service
sudo bash deploy/cover-search.sh pause
sudo bash deploy/cover-search.sh resume
```

Пауза выключает следующие запуски, текущая партия завершится сама. Партия выбирает до 60 заданий и через 15 минут перестаёт брать новые. Таймер проверяет наличие заданий через 45 секунд после завершения. Состояние `REVIEW` означает, что требуется визуальная проверка. Сравните фотографию, указанную в Grafana, с рецептом и проверьте атрибуцию. На VDS подставьте UUID из столбца ID вместо `RECIPE_ID` и выполните одну из команд

```bash
sudo bash deploy/cover-search.sh approve RECIPE_ID
sudo bash deploy/cover-search.sh reject RECIPE_ID
sudo bash deploy/cover-search.sh retry RECIPE_ID
```

Первые две команды меняют только `REVIEW`. Повтор доступен для `NO_MATCH`, `FAILED` и `SKIPPED`. Задание после одобрения подхватывается в следующей партии, при изменении лицензии или файла оно останавливается. Подробный отчёт `data/reports/cover-search.csv` и сводка по поставщикам, статусам и размеру на диске `data/reports/cover-search-summary.csv` обновляются после партии. Ожидающие проверки и пропуски учитываются отдельно от готовых обложек.

## Резервные копии и восстановление

- [Серверный сценарий](../deploy/sm.sh) создаёт дамп PostgreSQL перед сменой версии и ежедневно в 08:15 по Кипру, проверяет оглавление и публикует готовый файл в `data/backups`. Ручной запуск — `sudo bash deploy/sm.sh backup`. Копии на том же диске не защищают от потери VPS.
- До запуска для пользователей настройте отдельное зашифрованное хранилище вне VPS. Сохраняйте дампы, соответствующий каталог фотографий, `data/release`, `.env`, `.secrets` и при необходимости том Grafana. Контрольный план хранения — 7 ежедневных и 4 еженедельные копии. Внешнее копирование и удаление старых файлов здесь не автоматизированы. Регулярно проверяйте восстановление в изолированной установке по шагу 4. Удалите временные копии из `~/transfer` после проверки резервных. Следите за `df -h`, `sudo du -sh data/backups data/images` и `sudo docker system df`. Не запускайте `down -v` на рабочем проекте.
- При отказе проверьте `sudo journalctl -u smartmeal@auto.service` и `sudo bash deploy/sm.sh compose logs --tail 100 application web`. Сохранение `data/deploy.pending` блокирует дальнейшие автоматические обновления. `data/release` хранит SHA последней успешной версии. Проверка не гарантирует, что старая версия продолжает обслуживать запросы.
- Остановите `sudo systemctl stop smartmeal-auto.timer` и убедитесь, что активный деплой завершился. Если миграции совместимы, выполните `sudo bash deploy/sm.sh deploy ПОЛНЫЙ_SHA` для выбранного проверенного коммита. При несовместимой схеме сначала восстановите предшествующий дамп отдельно и оцените записи после него. Автоматического отката БД нет. После исправления `main` и проверки приложения снова запустите таймер.
- Для быстрого закрытия сайта используйте `sudo bash deploy/sm.sh compose stop caddy`. При возврате на Mac учитывайте новые записи на VPS. Не включайте оба расписания одновременно.
