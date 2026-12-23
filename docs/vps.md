# SmartMeal на smartmeal.io

Целевая машина — Contabo Cloud VPS 8, Ubuntu Server 26.04 LTS x86_64. Подойдёт и 24.04 LTS. На новом VPS я бы выбрал 26.04 с [поддержкой до мая 2031 года](https://ubuntu.com/about/release-cycle). [Docker Engine поддерживает обе версии](https://docs.docker.com/engine/install/ubuntu/). Переустановка ОС удаляет данные. Следующие команды рассчитаны на пустой сервер.

## Что запустится

- [Серверный Compose](../compose.vps.yml) работает отдельно от проекта на Mac. Caddy получает и продлевает сертификат, Nginx раздаёт React и проксирует `/api/` и `/media/` на Spring Boot. PostgreSQL 17, Redis, Actuator и Prometheus доступны только контейнерам. Grafana и внутренний вход в веб-клиент привязаны к loopback.
- Публичный сайт допускает чтение каталога и регистрацию. Caddy закрывает `/api/v1/admin*` и `/actuator*`. Nginx ограничивает частоту запросов, в частности вход и регистрацию. Spring проверяет JWT и роль администратора. Доступ к ОС только по SSH с ключом владельца.
- [GitHub Actions](../.github/workflows/smartmeal.yml) проверяет PR и изменения в `main`. После успешной проверки `main` публикует два образа с SHA коммита в GHCR и только затем обновляет `smartmeal-app:main`. VPS каждые пять минут проверяет этот указатель. GitHub не получает SSH-ключ, пароли БД или доступ к Docker на VPS.
- В [тарифе Cloud VPS 8](https://docs.contabo.com/docs/servers-hosting/vps/) 8 разделяемых vCPU, 24 ГБ RAM и 300 ГБ SSD. Фактический диск проверьте в заказе и через `lsblk`. В [вариантах заказа](https://contabo.com/en-us/vps/) встречается и 150 ГБ NVMe. На пилоте 21.12.2026 максимум Spring был около 841 МиБ RAM и 1,13 ядра, PostgreSQL — 300 МиБ и 1,01 ядра. Это замер 12 витрин, без стресс-теста публичного сайта. БД около 793 МиБ, прогноз 43 101 обложки WebP около 5,5 ГиБ. Стартовый запас достаточен. Следить за дампами, старыми образами, логами и историей цен.
- [Недельный замер Wolt](wolt-analysis.md#запуск-и-проверка) на Mac запланирован до 26.12.2026 09:00 по Кипру. Подготовить сервер можно заранее. Финальный дамп лучше делать после завершения замера. При переходе раньше отдельно перенесите сборщик и сверку либо зафиксируйте разрыв наблюдений.

## 1. Вход и защита VPS

**На Mac** создайте отдельную пару ключей. Укажите парольную фразу и сохраните её в менеджере паролей. Если файл уже есть, сначала выясните, какой это ключ. В Contabo передавайте только содержимое файла с окончанием `.pub`. Настройте второй фактор в Contabo, Porkbun и GitHub, сохраните коды восстановления офлайн.

```bash
ssh-keygen -t ed25519 -a 100 -f ~/.ssh/smartmeal_contabo -C smartmeal-mac
cat ~/.ssh/smartmeal_contabo.pub
```

В [Contabo Firewall](https://docs.contabo.com/docs/network-services/firewall/) **до привязки** к серверу разрешите TCP 22 для своего IP и TCP 80/443 для интернета. Учтите IPv6. При меняющемся IP заранее проверьте возможность обновить правило из панели. Остальные входящие порты держите закрытыми. Сохраните доступ к консоли восстановления на случай потери ключа.

При создании VPS укажите публичный ключ, если панель предлагает эту опцию. В консоли сервера проверьте отпечаток `ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub` и сравните с первым приглашением SSH. Войдите по IP с выданной Contabo учётной записью, пока DNS ещё указывает на старый адрес. [Инструкция Contabo для первого входа](https://help.contabo.com/en/support/solutions/articles/103000271398-how-do-i-setup-a-ssh-connection-).

**На VPS** из консоли root или через `sudo -i` создайте отдельного пользователя. Задайте локальный пароль для sudo. Вставьте в редактор одну строку из `smartmeal_contabo.pub`.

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
Host smartmeal-vps
    HostName VPS_IP
    User sergey
    IdentityFile ~/.ssh/smartmeal_contabo
    IdentitiesOnly yes
    ForwardAgent no
```

В новом терминале проверьте `ssh -o PasswordAuthentication=no -o KbdInteractiveAuthentication=no smartmeal-vps` и затем `sudo -v`. Только после успешной проверки **на VPS** выполните следующие команды. В дальнейшем все серверные команды рассчитаны на пользователя `sergey`.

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
PermitOpen 127.0.0.1:3000 127.0.0.1:8080
EOF
sudo sshd -t && sudo sshd -T | grep -E '^(allowusers|authenticationmethods|permitrootlogin|passwordauthentication|kbdinteractiveauthentication|permitopen) '
```

Убедитесь, что вывод соответствует файлу, затем выполните `sudo systemctl reload ssh` и снова войдите в отдельном терминале. Проверьте sudo. Только теперь закрывайте исходное соединение. [OpenSSH в Ubuntu](https://ubuntu.com/server/docs/how-to/security/openssh-server/) использует первое значение параметра, поэтому проверка фактических настроек важна.

## 2. Системные пакеты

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
git archive --format=tar.gz -o data/smartmeal-deploy.tar.gz origin/main \
  compose.vps.yml docker-compose.monitoring.yml deploy monitoring
ssh smartmeal-vps 'mkdir -m 700 -p ~/transfer'
scp data/smartmeal-deploy.tar.gz smartmeal-vps:transfer/
```

**На VPS** разверните конфигурацию из архива, принадлежащую root. Сценарий инициализации откажется работать поверх существующих данных. Запускайте команды управления из `/opt/smartmeal`.

```bash
sudo install -d -o root -g root -m 755 /opt/smartmeal
cd /opt/smartmeal
sudo tar --no-same-owner -xzf ~/transfer/smartmeal-deploy.tar.gz
sudo bash deploy/init.sh
sudoedit /opt/smartmeal/.env
sudo bash deploy/sm.sh compose config --quiet
sudo bash deploy/sm.sh compose up -d --wait postgres redis
```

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
  scp db.dump images.tar counts SHA256SUMS smartmeal-vps:transfer/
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
ssh -N -o ExitOnForwardFailure=yes -L 18080:127.0.0.1:8080 -L 13000:127.0.0.1:3000 smartmeal-vps
```

Откройте [SmartMeal](http://localhost:18080) и [Grafana](http://localhost:13000). Пароль Grafana для пользователя `admin` на сервере в `.secrets/grafana_password`. Для локального HTTP через туннель используйте браузер с поддержкой Secure cookie на localhost. Проверьте авторизацию, карточки с фото, создание меню, расчёт цен и дашборды. Через туннель доступна и модерация. Если локальный сайт тоже открыт на localhost, используйте отдельный профиль браузера, поскольку cookie не разделены по портам.

Перед публикацией проверьте перенесённые учётные записи, доступные пароли и активные сессии. Смена JWT-секрета сама по себе не отзывает refresh-токены из БД. Обработайте тестовые записи и старые сессии до открытия регистрации. В проекте роль администратора выдаётся по email. Сначала войдите в свой аккаунт через туннель, затем внесите проверенный адрес в `SMARTMEAL_ADMIN_EMAILS` и перезапустите приложение. Если есть сомнение, оставьте список пустым. Для публичного проекта отдельно проверьте права публикации текстов и фото и порядок обработки данных пользователей.

## 6. DNS и HTTPS

На 21.12.2026 у корня `smartmeal.io` обнаружены две A-записи, `207.207.210.229` и `207.207.210.107`, NS у Porkbun. Сверьте текущее состояние и сохраните старые значения для возврата. Убедитесь, что смена назначения домена согласована и не прервёт работу другого сайта.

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

Убедитесь, что локальная ночная очередь остановлена. У Mac и VPS теперь разные копии базы, поэтому блокировки PostgreSQL между ними не работают. Для дальнейшей локальной разработки с отключёнными загрузками задавайте `SMARTMEAL_WOLT_SCHEDULING_ENABLED=false` и `SMARTMEAL_PRICING_CRON=-`. Файл `monitoring/compose.analysis.yml` принудительно включает расписание, поэтому не запускайте его снова параллельно с VPS.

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

## Долгие операции

Запускайте одноразовый импорт под systemd, чтобы закрытие SSH и выключение Mac не оборвали работу. Для первого прогона подойдёт отчёт без загрузки фотографий и изменения рецептов.

```bash
sudo systemd-run --unit=smartmeal-import --collect --working-directory=/opt/smartmeal \
  /bin/bash deploy/sm.sh import MATCHING_REPORT
sudo journalctl -fu smartmeal-import
```

Отчёты будут в `data/reports`, фотографии — в `data/images`. `Ctrl+C` прекращает просмотр журнала. У импортёра выключены Flyway, повторная публикация событий при запуске и расписания цен. Доступ к файлам изображений у приложения только на чтение. В случае перезагрузки VPS проверьте прогресс и повторно запустите подходящую стадию.

До завершения фазы 22 текущий `IMAGES` сохраняет оригиналы и обрабатывает до 500 рецептов за запуск. Массовую загрузку пока не включайте. `TRANSLATE` до фазы 23 использует заглушку. Таймеры их не запускают.

## Резервные копии и восстановление

- [Серверный сценарий](../deploy/sm.sh) создаёт дамп PostgreSQL перед сменой версии и ежедневно в 08:15 по Кипру, проверяет оглавление и публикует готовый файл в `data/backups`. Ручной запуск — `sudo bash deploy/sm.sh backup`. Копии на том же диске не защищают от потери VPS.
- До запуска для пользователей настройте отдельное зашифрованное хранилище вне VPS. Сохраняйте дампы, соответствующий каталог фотографий, `data/release`, `.env`, `.secrets` и при необходимости том Grafana. Контрольный план хранения — 7 ежедневных и 4 еженедельные копии. Внешнее копирование и удаление старых файлов здесь не автоматизированы. Регулярно проверяйте восстановление в изолированной установке по шагу 4. Удалите временные копии из `~/transfer` после проверки резервных. Следите за `df -h`, `sudo du -sh data/backups data/images` и `sudo docker system df`. Не запускайте `down -v` на рабочем проекте.
- При отказе проверьте `sudo journalctl -u smartmeal@auto.service` и `sudo bash deploy/sm.sh compose logs --tail 100 application web`. Сохранение `data/deploy.pending` блокирует дальнейшие автоматические обновления. `data/release` хранит SHA последней успешной версии. Проверка не гарантирует, что старая версия продолжает обслуживать запросы.
- Остановите `sudo systemctl stop smartmeal-auto.timer` и убедитесь, что активный деплой завершился. Если миграции совместимы, выполните `sudo bash deploy/sm.sh deploy ПОЛНЫЙ_SHA` для выбранного проверенного коммита. При несовместимой схеме сначала восстановите предшествующий дамп отдельно и оцените записи после него. Автоматического отката БД нет. После исправления `main` и проверки приложения снова запустите таймер.
- Для быстрого закрытия сайта используйте `sudo bash deploy/sm.sh compose stop caddy`. При возврате на Mac учитывайте новые записи на VPS. Не включайте оба расписания одновременно.
