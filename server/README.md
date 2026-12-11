# EDUAI — Java server (Spring Boot)

Saytning server qismi endi **Java 21 + Spring Boot 3.5** da. Sahifalar (`../public`)
o'zgarmadi: ular jar ichiga qo'shiladi va shu server orqali ochiladi.

## Tuzilishi

```
server/src/main/java/uz/eduai/
  EduaiApplication.java      ishga tushirish (DATABASE_URL ni JDBC ga o'giradi)
  core/      Settings (barcha sozlamalar), Db (SQL yordamchi), xatolar, Ids
  web/       xavfsizlik filtrlari, qurilma cookie, IP, .html siz sahifalar, 404
  auth/      ro'yxatdan o'tish, kirish, sessiyalar, Google, parolni tiklash, email, limitlar
  ai/        AI Teacher, Smart PDF, Test, Kartochkalar, foydalanish limitlari (UsageService)
  account/   Natijalar, Arxiv, Profil, /api/config, aloqa formasi
  payments/  Payme, Click, Uzum, /api/checkout
server/src/main/resources/
  application.properties     sozlamalar (env o'zgaruvchilari bilan almashtiriladi)
  db/migration/              baza jadvallari (Flyway, avtomatik qo'llanadi)
server/src/test/java/uz/eduai/  testlar (haqiqiy PostgreSQL bilan, internet shart emas)
```

API manzillari va javoblari eski Netlify versiyasi bilan **bir xil**, shuning uchun
`public/js` dagi kod o'zgarmagan.

## Kompyuterda ishga tushirish

Hech narsa sozlash shart emas — vaqtinchalik baza va "soxta AI" bilan ishlaydi:

```powershell
cd server; .\mvnw.cmd spring-boot:test-run "-Dspring-boot.run.main-class=uz.eduai.DevServer"
```

Keyin brauzerda: http://localhost:8080. To'xtatish: `Ctrl+C` (ma'lumotlar o'chadi).
Haqiqiy AI javoblari uchun oldin `$env:ANTHROPIC_API_KEY = "..."` qo'ying.

## Testlar

```powershell
cd server; .\mvnw.cmd test
```

21 ta test (6 ta sinf): kirish va parollar (eski Better Auth parollari ham), parolni tiklash,
Google, bepul/Pro limitlari va himoyalar, 4 ta AI vositasi, arxiv va fayl yuklab olish,
profil, Payme, Click, Uzum. Testlar o'zi PostgreSQL ishga tushiradi; Claude, Google va Uzum
soxta server bilan almashtirilgan — pul ham, API krediti ham sarflanmaydi.

## Serverga yuklash

Java'ga doimiy ishlaydigan server kerak (Netlify Java'ni ishga tushira olmaydi).
**VPS uchun tayyor skriptlar va qadamma-qadam qo‘llanma: `../deploy/README.md`.**

1. **Jar yasash:** `.\mvnw.cmd -DskipTests package` → `server/target/eduai.jar`.
   Ishga tushirish: `java -jar eduai.jar` (Java 21+).
2. **Yoki Docker:** loyiha ildizidagi `Dockerfile` (Render, Railway, Fly.io yoki har qanday VPS).
3. **Hosting variantlari:**
   - **O'zbekistondagi VPS** (masalan, mahalliy hosting provayderlari): shaxsiy ma'lumotlarni
     O'zbekistonda saqlash talabiga mos keladi. Server oldiga nginx yoki Caddy (HTTPS uchun) qo'yiladi.
   - **Render / Railway / Fly.io**: Dockerfile bilan oson, lekin serverlar chet elda.
4. Server **8080** portda ishlaydi (`PORT` bilan o'zgartiriladi). Proksi orqasida bo'lsa,
   proksi `X-Forwarded-For` va `X-Forwarded-Proto` yuborishi kerak.

## Sozlamalar (environment variables)

| O'zgaruvchi | Nima uchun | Majburiy |
|---|---|---|
| `DATABASE_URL` | PostgreSQL: `postgres://user:parol@host:5432/db?sslmode=require` | ha |
| `SITE_URL` | Saytning manzili, masalan `https://eduai.uz` (havolalar, cookie, Google) | ha |
| `ANTHROPIC_API_KEY` | Claude kaliti (console.anthropic.com). Netlify'dagi AI Gateway endi yo'q | AI uchun |
| `ANTHROPIC_BASE_URL` | Boshqa Claude-mos manzil, masalan `https://api.experientiallabs.ai` (Experiential Labs shlyuzi) | yo'q |
| `AI_MODEL` | Standart: `claude-opus-5-5` | yo'q |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | "Google orqali kirish" | yo'q |
| `SMTP_USER`, `SMTP_PASS` | Gmail va App password — "Parolni unutdim" | yo'q |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_FROM` | Gmail bo'lmasa | yo'q |
| `BREVO_API_KEY`, `MAIL_FROM` | Xatlarni Brevo HTTPS API orqali yuborish (SMTP bloklangan hostinglar, masalan Render Free) | yo'q |
| `CONTACT_EMAIL` | Aloqa formasidagi xabarlar shu emailga ham keladi | yo'q |
| `PAYME_MERCHANT_ID`, `PAYME_KEY`, `PAYME_TEST` | Payme | yo'q |
| `CLICK_SERVICE_ID`, `CLICK_MERCHANT_ID`, `CLICK_SECRET_KEY` | Click | yo'q |
| `UZUM_API_URL`, `UZUM_TERMINAL_ID`, `UZUM_API_KEY` | Uzum | yo'q |
| `PRO_PRICE_UZS` | Narx (standart 49000) | yo'q |
| `PRO_DAILY_LIMIT`, `FREE_DEVICE_LIMIT`, `FREE_IP_DAILY`, `FREE_GLOBAL_DAILY` | Limitlar (30 / 3 / 20 / 300) | yo'q |
| `AI_REFUSAL_FALLBACK` | `0` = Claude rad etsa, boshqa modelga o'tkazmaslik | yo'q |
| `ADMIN_EMAILS` | Admin panel (`/admin`) ochiladigan email(lar), vergul bilan. Email Google orqali tasdiqlangan bo'lishi shart | yo'q |
| `FILE_KEEP_PER_USER`, `FILE_KEEP_DAYS` | Yuklangan asl fayllarni saqlash: har bir foydalanuvchiga oxirgi 20 ta, 30 kungacha (konspektlar qoladi) | yo'q |
| `TRUSTED_ORIGINS` | Qo'shimcha domenlar (vergul bilan) | yo'q |

Kalitlarni hech qachon kodga yoki chatga yozmang — faqat hostingning "Environment" bo'limiga.

## Netlify'dan ko'chishda

- **Baza:** eski Netlify bazasini ishlatish uchun bir marta `FLYWAY_BASELINE_ON_MIGRATE=true` va
  `FLYWAY_BASELINE_VERSION=20261127200000` qo'ying (eski jadvallar qayta yaratilmaydi, faqat
  yangi ikkitasi qo'shiladi). Yangi bo'sh bazada bu kerak emas.
- **Foydalanuvchilar** o'z parollari bilan kiraveradi (parol formati bir xil). Faqat bir marta
  qayta kirish kerak bo'ladi — sessiyalar endi xavfsizroq saqlanadi.
- **Google Console:** yangi manzilni qo'shing: `{SITE_URL}/api/auth/callback/google`.
- **Payme / Click / Uzum** kabinetida to'lov manzillarini yangi domenga o'zgartiring:
  `/api/payme`, `/api/click/prepare`, `/api/click/complete`, `/api/uzum/callback`.
- **Eski PDF fayllar** Netlify Blobs'da qolgan: konspektlar ko'rinadi, lekin asl faylni yuklab
  bo'lmaydi. Yangi fayllar bazada saqlanadi.
- **Aloqa formasi** xabarlari endi `contact_messages` jadvalida (Netlify Forms o'rniga).
- `netlify/` papkasi — eski versiya. Yangi server ishlay boshlagach o'chirsa bo'ladi.
