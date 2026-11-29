# EDUAI'ni VPS'ga joylashtirish — qadamma-qadam

Natija: sayt `https://sizning-domeningiz` da ishlaydi, HTTPS avtomatik, server qulasa
o'zi qayta yonadi, baza har kuni zaxiralanadi. Har bir yangilash — bitta buyruq.

| Fayl | Vazifasi |
|---|---|
| `setup.sh` | Yangi serverni bir marta sozlaydi: Java 21, PostgreSQL, Caddy (HTTPS), firewall, xizmat, zaxira |
| `update.ps1` | Kompyuteringizdan: testlar → jar yasash → serverga yuklash → qayta ishga tushirish → tekshirish |
| `eduai.env.example` | Sozlamalar namunasi (serverda `/etc/eduai/eduai.env` bo'ladi) |
| `eduai.service` | Saytni doim ishlab turadigan xizmat qiladi (systemd) |
| `Caddyfile` | Domen → HTTPS → Java ilova |
| `backup.sh` | Har kuni 03:30 da baza nusxasi, oxirgi 14 kun saqlanadi |

---

## 1. VPS sotib oling

- **Tizim:** Ubuntu 24.04
- **Hajm:** kamida 2 GB RAM, 1–2 yadro, 20 GB disk (Java + PostgreSQL uchun yetadi)
- **Joylashuv:** O'zbekiston (shaxsiy ma'lumotlar qonuni uchun)
- Sotib olgach sizga **IP manzil** va **root paroli** (yoki SSH kalit) beriladi.

## 2. Domenni serverga ulang

Domen sotib olingan joyning DNS sozlamalarida ikkita **A yozuv** qo'shing:

| Nom | Turi | Qiymat |
|---|---|---|
| `@` | A | VPS IP manzili |
| `www` | A | VPS IP manzili |

Kuchga kirishi 5 daqiqadan bir necha soatgacha. Tekshirish: `ping sizning-domeningiz` — VPS IP chiqishi kerak.

## 3. Serverni sozlang (bir marta)

Kompyuteringizda, `web` papkasida PowerShell:

```powershell
.\deploy\update.ps1 -Server root@VPS-IP -Setup -Domain sizning-domeningiz
```

Parol so'ralsa — VPS paroli (yozganda ko'rinmaydi, bu normal). Bir necha daqiqa davom etadi.

## 4. Kalitlarni kiriting

```powershell
ssh root@VPS-IP
```
```bash
nano /etc/eduai/eduai.env
```

Kamida `ANTHROPIC_API_KEY` ni to'ldiring (bo'lmasa AI vositalari ishlamaydi). Qolganlari
(Gmail, Google, Payme, Click, Uzum) — tayyor bo'lganda. Saqlash: `Ctrl+O`, `Enter`, chiqish: `Ctrl+X`.
Baza manzili va paroli allaqachon yozilgan — ularga tegmang.

Kalitlarni hech qachon chatga, kodga yoki GitHub'ga yozmang — faqat shu faylga.

## 5. Saytni yuklang

```powershell
.\deploy\update.ps1 -Server root@VPS-IP
```

Skript: testlarni ishlatadi → `eduai.jar` yasaydi → serverga yuklaydi → qayta ishga tushiradi →
sayt javob berguncha kutadi. Oxirida **"Done: the new version is live."** chiqishi kerak.
Keyingi har bir yangilashda ham faqat shu buyruq.

Yangi versiya ishga tushmasa, skript oxirgi xatolarni ko'rsatadi va eski versiyaga
qaytish buyrug'ini yozadi.

## 6. Tekshiring

- `https://sizning-domeningiz` — bosh sahifa ochiladi, manzil satrida qulf belgisi
- Ro'yxatdan o'ting → AI Teacher'ga savol bering → javob keladi
- `https://sizning-domeningiz/yoq-sahifa` — o'zbekcha 404 sahifa
- Telefonda ham oching

## 7. (Ixtiyoriy) Eski Netlify foydalanuvchilarini ko'chirish

Hozirgi saytda ro'yxatdan o'tganlarni saqlab qolish uchun. Netlify → Project configuration →
Environment variables'dan `NETLIFY_DB_URL` qiymatini oling (chatga yozmang), keyin serverda:

```bash
systemctl stop eduai
sudo -u postgres dropdb eduai && sudo -u postgres createdb -O eduai eduai
pg_dump --no-owner --no-acl "NETLIFY_DB_URL_SHU_YERGA" | sudo -u postgres psql -d eduai
sudo -u postgres psql -d eduai -c "REASSIGN OWNED BY postgres TO eduai;"
```

So'ng `/etc/eduai/eduai.env` da ikki qatorning boshidagi `#` ni olib tashlang
(`FLYWAY_BASELINE_ON_MIGRATE` va `FLYWAY_BASELINE_VERSION`) va `systemctl start eduai`.
Foydalanuvchilar eski parollari bilan kiradi (bir marta qayta kirish kerak).

## 8. Ko'chgandan keyin tashqi xizmatlarda manzilni yangilang

- **Google Cloud Console** → Credentials → OAuth client → Authorized redirect URIs:
  `https://sizning-domeningiz/api/auth/callback/google`
- **Payme / Click / Uzum** kabinetlari: `https://sizning-domeningiz/api/payme`,
  `/api/click/prepare`, `/api/click/complete`, `/api/uzum/callback`

---

## Kundalik buyruqlar (serverda)

| Nima qilish | Buyruq |
|---|---|
| Sayt holati | `systemctl status eduai` |
| Jonli loglar | `journalctl -u eduai -f` (chiqish: `Ctrl+C`) |
| Qayta ishga tushirish | `systemctl restart eduai` |
| Sozlamalarni o'zgartirish | `nano /etc/eduai/eduai.env` → `systemctl restart eduai` |
| Zaxiralar | `ls -lh /var/backups/eduai` |
| Zaxiradan tiklash | `sudo -u postgres pg_restore -d eduai --clean /var/backups/eduai/eduai-SANA.dump` |
| Aloqa formasi xabarlari | `sudo -u postgres psql -d eduai -c "SELECT created_at, name, contact, message FROM contact_messages ORDER BY id DESC LIMIT 20;"` |

**Muhim:** zaxiralar shu serverning o'zida turadi. Server butunlay ishdan chiqsa, ular ham
yo'qoladi — vaqti-vaqti bilan bittasini kompyuteringizga ham ko'chirib oling:
`scp root@VPS-IP:/var/backups/eduai/eduai-SANA.dump .`
