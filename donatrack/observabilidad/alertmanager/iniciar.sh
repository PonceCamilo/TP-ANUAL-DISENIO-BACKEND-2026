#!/bin/sh
# Entrega 7 · Arma la configuración de Alertmanager y lo arranca.
#
# Prometheus evalúa las reglas (alertas.yml, alertas-donaciones.yml) y le pasa las
# alertas activas a Alertmanager, que decide a quién avisar:
#   - severidad critica o alta: un mail a la administración, y otro cuando se resuelve;
#   - severidad aviso: no se manda, se ve en http://localhost:9093, en Prometheus y en Grafana.
#
# El archivo se arma acá porque Alertmanager no lee variables de entorno en su
# configuración, y los datos del servidor de correo salen del .env (los mismos
# MAIL_* que usa Autenticación). Sin MAIL_HOST, o sin a quién mandarle, no se manda
# nada y las alertas quedan solo a la vista.
#
# Variables: MAIL_HOST, MAIL_PORT (587), MAIL_USERNAME, MAIL_PASSWORD,
# ALERTAS_EMAIL (por defecto AUTH_ADMINISTRADOR_EMAIL), ALERTAS_REMITENTE (por
# defecto MAIL_USERNAME) y ALERTAS_SMTP_TLS (true; false solo para un servidor de
# prueba sin TLS).
set -eu

CONFIG=/tmp/alertmanager.yml
DESTINO="${ALERTAS_EMAIL:-${AUTH_ADMINISTRADOR_EMAIL:-}}"
REMITENTE="${ALERTAS_REMITENTE:-${MAIL_USERNAME:-alertas@donatrack.local}}"
TLS="${ALERTAS_SMTP_TLS:-true}"

# Un valor entre comillas simples de YAML: una comilla adentro se escribe doble.
yaml() {
  printf "'%s'" "$(printf '%s' "$1" | sed "s/'/''/g")"
}

if [ "$TLS" != "true" ] && [ "$TLS" != "false" ]; then
  echo "[alertmanager] ALERTAS_SMTP_TLS tiene que ser true o false (vale '$TLS')." >&2
  exit 1
fi

if [ -n "${MAIL_HOST:-}" ] && [ -n "$DESTINO" ]; then
  cat > "$CONFIG" <<EOF
global:
  smtp_smarthost: $(yaml "${MAIL_HOST}:${MAIL_PORT:-587}")
  smtp_from: $(yaml "DonaTrack <${REMITENTE}>")
  smtp_auth_username: $(yaml "${MAIL_USERNAME:-}")
  smtp_auth_password: $(yaml "${MAIL_PASSWORD:-}")
  smtp_require_tls: ${TLS}

route:
  receiver: solo-a-la-vista
  group_by: ['alertname']
  group_wait: 30s
  group_interval: 5m
  repeat_interval: 4h
  routes:
    - receiver: administracion
      matchers:
        - severidad=~"critica|alta"

receivers:
  - name: solo-a-la-vista
  - name: administracion
    email_configs:
      - to: $(yaml "$DESTINO")
        send_resolved: true
        headers:
          Subject: '[DonaTrack] {{ if eq .Status "firing" }}Alerta{{ else }}Resuelta{{ end }}: {{ .CommonLabels.alertname }}'
EOF
  echo "[alertmanager] Las alertas críticas y altas se avisan por mail."
else
  cat > "$CONFIG" <<EOF
route:
  receiver: solo-a-la-vista
  group_by: ['alertname']

receivers:
  - name: solo-a-la-vista
EOF
  echo "[alertmanager] Sin MAIL_HOST o sin destinatario (ALERTAS_EMAIL o AUTH_ADMINISTRADOR_EMAIL):"
  echo "[alertmanager] no se mandan mails; las alertas se ven en http://localhost:9093."
fi

exec /bin/alertmanager \
  --config.file="$CONFIG" \
  --storage.path=/alertmanager \
  --web.external-url=http://localhost:9093
