#!/usr/bin/env bash
# EDUAI — fresh Ubuntu 24.04 VPS setup (run ONCE, as root):
#   DOMAIN=eduai.uz bash setup.sh
# Installs Java 21, PostgreSQL and Caddy (automatic HTTPS), creates the database,
# the "eduai" service, a firewall and daily database backups.
# After this, upload the site with deploy/update.ps1 from your computer.
set -euo pipefail

DOMAIN="${DOMAIN:-}"
if [[ -z "$DOMAIN" ]]; then
  echo "Domen kiriting, masalan:  DOMAIN=eduai.uz bash setup.sh" >&2
  exit 1
fi
if [[ $EUID -ne 0 ]]; then
  echo "root sifatida ishga tushiring (sudo -i)" >&2
  exit 1
fi
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

echo "==> 1/7 Paketlar: Java 21, PostgreSQL, Caddy, firewall"
export DEBIAN_FRONTEND=noninteractive
apt-get update -y
apt-get upgrade -y
apt-get install -y openjdk-21-jre-headless postgresql caddy ufw unattended-upgrades openssl

echo "==> 2/7 Firewall: faqat SSH (22), HTTP (80), HTTPS (443)"
ufw allow OpenSSH
ufw allow 80/tcp
ufw allow 443/tcp
ufw --force enable

echo "==> 3/7 Tizim foydalanuvchisi va papkalar"
id eduai >/dev/null 2>&1 || useradd --system --home /opt/eduai --shell /usr/sbin/nologin eduai
mkdir -p /opt/eduai /etc/eduai /var/backups/eduai
chown eduai:eduai /opt/eduai

echo "==> 4/7 Baza"
if [[ ! -f /etc/eduai/eduai.env ]]; then
  DB_PASS="$(openssl rand -hex 24)"
  sudo -u postgres psql -v ON_ERROR_STOP=1 -c "CREATE ROLE eduai LOGIN PASSWORD '${DB_PASS}';"
  sudo -u postgres createdb -O eduai eduai

  sed -e "s#__DOMAIN__#${DOMAIN}#g" -e "s#__DB_PASS__#${DB_PASS}#g" "$HERE/eduai.env.example" > /etc/eduai/eduai.env
  chmod 600 /etc/eduai/eduai.env
  echo "    Sozlamalar fayli yaratildi: /etc/eduai/eduai.env"
else
  echo "    /etc/eduai/eduai.env allaqachon bor — baza va sozlamalarga tegilmadi"
fi

echo "==> 5/7 Xizmat (systemd): server qulasa yoki VPS qayta yoqilsa, sayt o'zi ishga tushadi"
install -m 644 "$HERE/eduai.service" /etc/systemd/system/eduai.service
systemctl daemon-reload
systemctl enable eduai

echo "==> 6/7 HTTPS (Caddy): sertifikat avtomatik olinadi va yangilanadi"
sed "s#__DOMAIN__#${DOMAIN}#g" "$HERE/Caddyfile" > /etc/caddy/Caddyfile
systemctl enable caddy
systemctl restart caddy

echo "==> 7/7 Har kungi baza zaxirasi (03:30, oxirgi 14 kun saqlanadi)"
install -m 755 "$HERE/backup.sh" /usr/local/bin/eduai-backup
echo "30 3 * * * root /usr/local/bin/eduai-backup" > /etc/cron.d/eduai-backup
chmod 644 /etc/cron.d/eduai-backup

echo
echo "Tayyor. Keyingi qadamlar:"
echo "  1. Kalitlarni yozing:   nano /etc/eduai/eduai.env   (ANTHROPIC_API_KEY va boshqalar)"
echo "  2. Kompyuteringizdan:   deploy\\update.ps1 -Server root@<VPS-IP>"
echo "  3. Tekshirish:          https://${DOMAIN}"
