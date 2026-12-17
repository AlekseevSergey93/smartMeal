"""Send one explicit test through the provisioned Grafana integration, only when routing is enabled."""
import base64
import json
from pathlib import Path
import subprocess
import sys
from urllib.error import URLError
from urllib.request import Request, urlopen

root = Path(__file__).resolve().parents[1]
compose = ["docker", "compose", "-f", "docker-compose.yml", "-f", "docker-compose.monitoring.yml"]
endpoint = "/apis/notifications.alerting.grafana.app/v1beta1/namespaces/default/receivers"


def api(path, body=None):
    request = Request("http://" + host + path, json.dumps(body).encode() if body else None,
                      headers={"Content-Type": "application/json", "Authorization": auth})
    try:
        with urlopen(request, timeout=30) as response:
            return json.load(response)
    except URLError:
        sys.exit("Grafana недоступна или отклонила запрос. Проверьте запуск и локальный пароль.")


host = subprocess.check_output(compose + ["port", "grafana", "3000"], cwd=root, text=True).strip()
if not host.startswith("127.0.0.1:"):
    sys.exit("Ожидался локальный адрес Grafana.")
password = (root / ".secrets/grafana_password").read_bytes().strip()
auth = "Basic " + base64.b64encode(b"admin:" + password).decode()
routes = api("/api/v1/provisioning/policies").get("routes", [])
if not any(route["receiver"] == "smartmeal-telegram" for route in routes):
    sys.exit("Telegram выключен. Заполните SMARTMEAL_TELEGRAM_CHAT_ID в .env и пересоздайте Grafana.")
receiver = next(r for r in api(endpoint)["items"] if r["spec"]["title"] == "smartmeal-telegram")
integration = next(i for i in receiver["spec"]["integrations"] if i["type"] == "telegram")
result = api(endpoint + "/" + receiver["metadata"]["name"] + "/test", {
    "integration": integration,
    "alert": {"labels": {"alertname": "SmartMeal test", "severity": "critical"},
              "annotations": {"summary": "Проверка доставки. Действия не требуются."}},
})
if result.get("status") != "success":
    sys.exit("Отправка не подтверждена. Проверьте токен, chat_id и разрешение боту писать в чат.")
print("Grafana подтвердила отправку тестового сообщения в Telegram.")
