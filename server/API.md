# EDUAI API — o'rganish uchun qo'llanma

Bu faylda Java serverdagi **har bir endpoint** bor: qaysi HTTP metod bilan chaqiriladi,
nima yuboriladi, nima qaytadi va qaysi Java faylda yozilgan.

---

## 1. Asosiy tushunchalar

**Endpoint** — serverdagi manzil + metod juftligi. Masalan `GET /api/profile` va
`POST /api/profile` — ikki xil endpoint bo'lishi mumkin.

**HTTP metodlar** (bizda uchtasi ishlatiladi):

| Metod | Ma'nosi | Bizda misol |
|---|---|---|
| `GET` | Ma'lumotni **o'qish**. Serverda hech narsa o'zgarmaydi. Brauzer manzil satriga yozilganda ham GET ketadi. | `GET /api/profile` — profilni ko'rish |
| `POST` | Yangi narsa **yaratish** yoki **amal bajarish**. Ma'lumot so'rov tanasida (body) yuboriladi. | `POST /api/quiz` — yangi test yaratish |
| `DELETE` | Narsani **o'chirish**. | `DELETE /api/archive/conversation?id=5` |

`PUT`/`PATCH` (o'zgartirish) ham bor, lekin bizda o'zgartirishlar ham `POST` bilan
qilinadi (`POST /api/auth/update-user`) — eski Better Auth shunday qilgan edi va sahifalar
o'zgarmasligi uchun shu saqlangan.

**Ma'lumot qanday yuboriladi:**
- **JSON body** — `Content-Type: application/json`, masalan `{"email":"a@b.uz","password":"..."}`
- **Query parametr** — manzil oxirida: `/api/cards/deck?id=7&all=1`
- **Form** — `application/x-www-form-urlencoded` (aloqa formasi, Click)
- **Multipart** — fayl yuklash (`/api/pdf`)

**Kirgan foydalanuvchi qanday aniqlanadi:** kirishda server `eduai_session` cookie beradi
(HttpOnly — JavaScript o'qiy olmaydi). Brauzer uni har so'rovda o'zi yuboradi.
Java'da metodga `AuthUser user` parametri qo'shilsa, endpoint faqat kirganlar uchun bo'ladi
(`auth/CurrentUserResolver.java`), aks holda **401** qaytadi.

**Status kodlar** (javob raqami):

| Kod | Ma'nosi | Qachon |
|---|---|---|
| 200 | OK | hammasi joyida |
| 201 | Created | yangi narsa yaratildi (kartochkalar, test natijasi) |
| 302 / 303 | Redirect | brauzer boshqa sahifaga yuboriladi (Google, parol havolasi) |
| 400 | Bad Request | noto'g'ri ma'lumot (bo'sh mavzu, qisqa parol) |
| 401 | Unauthorized | kirilmagan yoki parol noto'g'ri |
| 402 | Payment Required | bepul urinishlar tugadi → Pro kerak |
| 403 | Forbidden | boshqa saytdan kelgan so'rov (CSRF himoyasi) |
| 404 | Not Found | yo'q narsa yoki boshqa foydalanuvchiniki |
| 405 | Method Not Allowed | noto'g'ri metod (masalan GET o'rniga DELETE) |
| 413 | Too Large | fayl 4 MB dan katta |
| 415 | Unsupported | qo'llab-quvvatlanmaydigan fayl turi |
| 422 | Unprocessable | email band / fayl o'qilmadi / AI rad etdi |
| 429 | Too Many Requests | limit: juda ko'p urinish, kunlik limit |
| 500 / 502 / 503 | Server xatosi | ichki xato / AI xatosi / AI sozlanmagan |

Xato javobi doim JSON: `{"error": "limit_reached"}` yoki kirish sahifalari uchun
`{"code": "INVALID_EMAIL_OR_PASSWORD", "message": "..."}`. Sahifalar shu kodga qarab
o'zbekcha xabar chiqaradi (`public/js/common.js` → `MESSAGES`).

Belgilar: 🔓 — hamma uchun, 🔒 — faqat kirgan foydalanuvchi, 🏦 — faqat to'lov tizimi serveri.

---

## 2. Kirish va hisob — `/api/auth/*`

Fayllar: `auth/AuthController.java`, `auth/GoogleAuthController.java`

| Metod | Endpoint | | Nima qiladi |
|---|---|---|---|
| POST | `/api/auth/sign-up/email` | 🔓 | Ro'yxatdan o'tkazadi va darhol kirgizadi |
| POST | `/api/auth/sign-in/email` | 🔓 | Email va parol bilan kirish |
| GET | `/api/auth/get-session` | 🔓 | Kim kirganini aytadi (kirmagan bo'lsa `null`) |
| POST | `/api/auth/sign-out` | 🔓 | Chiqish: sessiyani o'chiradi |
| GET | `/api/auth/list-accounts` | 🔒 | Kirish usullari: parol, Google |
| POST | `/api/auth/update-user` | 🔒 | Ismni o'zgartirish |
| POST | `/api/auth/change-password` | 🔒 | Parolni almashtirish |
| POST | `/api/auth/request-password-reset` | 🔓 | "Parolni unutdim": emailga havola yuboradi |
| GET | `/api/auth/reset-password/{token}` | 🔓 | Emaildagi havola: tokenni tekshirib `/reset` ga yuboradi |
| POST | `/api/auth/reset-password` | 🔓 | Yangi parolni saqlash |
| POST | `/api/auth/sign-in/social` | 🔓 | Google orqali kirishni boshlash |
| POST | `/api/auth/link-social` | 🔒 | Google'ni mavjud hisobga ulash |
| GET | `/api/auth/callback/google` | 🔓 | Google qaytaradigan manzil |

**`POST /api/auth/sign-up/email`**
- Body: `{"name": "Ali", "email": "ali@mail.uz", "password": "kamida8belgi"}`
- 200: `{"user": {"id": "...", "name": "Ali", "email": "ali@mail.uz", ...}}` + `eduai_session` cookie
- Xatolar: 400 `INVALID_EMAIL` / `PASSWORD_TOO_SHORT`, 422 `USER_ALREADY_EXISTS`, 429 (bitta tarmoqdan soatiga 5 tadan ko'p)
- Ichida: email kichik harfga o'tkaziladi, parol **scrypt** bilan xeshlanadi
  (`PasswordHasher.java`), `user` va `account` jadvallariga yoziladi, sessiya ochiladi.

**`POST /api/auth/sign-in/email`**
- Body: `{"email": "...", "password": "..."}`
- 200: `{"user": {...}}` + cookie. 401 `INVALID_EMAIL_OR_PASSWORD`.
- Email yo'q bo'lsa ham javob bir xil va bir xil vaqt oladi — begona odam qaysi email
  ro'yxatdan o'tganini bila olmaydi.

**`GET /api/auth/get-session`** — har bir ichki sahifa ochilganda chaqiriladi.
Javob: `{"session": {...}, "user": {...}}` yoki `null` (sahifa sizni `/login` ga yuboradi).

**`POST /api/auth/change-password`** 🔒
- Body: `{"currentPassword": "...", "newPassword": "...", "revokeOtherSessions": true}`
- 400 `INVALID_PASSWORD` — joriy parol noto'g'ri. `true` bo'lsa boshqa qurilmalardan chiqarib yuboradi.

**Parolni tiklash (3 qadam):**
1. `POST /api/auth/request-password-reset` `{"email": "...", "redirectTo": "/reset"}` →
   har doim 200 (email bor-yo'qligi oshkor qilinmaydi). Bor bo'lsa, 1 soatlik token
   `verification` jadvaliga yoziladi va emailga havola ketadi.
2. Foydalanuvchi havolani bosadi → `GET /api/auth/reset-password/{token}` → 302 `/reset?token=...`
3. `POST /api/auth/reset-password` `{"token": "...", "newPassword": "..."}` → 200.
   Token bir marta ishlaydi, barcha eski sessiyalar yopiladi.

**Google bilan kirish (OAuth 2.0 + PKCE):**
1. `POST /api/auth/sign-in/social` `{"provider": "google", "callbackURL": "/app"}` → `{"url": "https://accounts.google.com/..."}`
2. Brauzer Google'ga o'tadi, foydalanuvchi rozilik beradi.
3. Google → `GET /api/auth/callback/google?code=...&state=...` → server kodni tokenga
   almashtiradi, email'ni oladi, hisob topadi yoki yaratadi → 302 `/app`.
- `state` cookie bilan tekshiriladi — boshqa birov sizni o'z hisobiga kirgizib qo'ya olmaydi.

---

## 3. AI vositalari

Fayllar: `ai/TeacherController.java`, `PdfController.java`, `QuizController.java`,
`CardsController.java`. Hammasi `ai/AiService.java` orqali Claude'ga murojaat qiladi.

Har bir AI so'rovda (`AiService.run`):
1. **Limit tekshiriladi va bitta urinish band qilinadi** (`UsageService.reserve`):
   bepul — jami 3 ta, Pro — kuniga 30 ta, qurilma/tarmoq/kunlik himoyalar.
2. **Claude chaqiriladi** (model `claude-opus-5-5`, effort `low`).
3. **Xato bo'lsa urinish qaytariladi** (`refund`) — talaba yo'qotmaydi.

Javobda doim `usage` bor — sahifa yuqoridagi "Bepul: 2/3" yozuvini shu bilan yangilaydi.
Limit xatolari: 402 `limit_reached` / `device_limit`, 429 `daily_limit` / `network_limit` / `free_busy`.

| Metod | Endpoint | | Nima qiladi |
|---|---|---|---|
| GET | `/api/teacher` | 🔒 | Tarif va qolgan urinishlar |
| POST | `/api/teacher` | 🔒 | AI Teacher'ga savol, javob arxivga yoziladi |
| POST | `/api/pdf` | 🔒 | Fayldan konspekt (PDF, Word, matn) |
| POST | `/api/quiz` | 🔒 | Mavzu yoki matndan test yaratish |
| POST | `/api/quiz/result` | 🔒 | Yechilgan test natijasini saqlash (AI emas) |
| GET | `/api/cards` | 🔒 | Kartochka to'plamlari ro'yxati |
| GET | `/api/cards/deck?id=N` | 🔒 | Bugun takrorlanadigan kartochkalar (`&all=1` — hammasi) |
| POST | `/api/cards` | 🔒 | AI bilan yangi to'plam yaratish |
| POST | `/api/cards/review` | 🔒 | Kartochkaga baho → keyingi takrorlash vaqti |

**`POST /api/teacher`**
- Body: `{"messages": [{"role": "user", "content": "Fotosintez nima?"}], "conversation_id": 12}`
  (`messages` — suhbat tarixi, oxirgi 12 tasi; oxirgisi `user` bo'lishi shart)
- 200: `{"reply": "...", "usage": {...}, "conversation_id": 12}`
- `conversation_id` berilmasa yangi suhbat ochiladi. Boshqa odamning suhbatiga yozib bo'lmaydi.

**`POST /api/pdf`** (multipart)
- Maydonlar: `file` (4 MB gacha, `.pdf`, `.docx`, `.txt`, `.md`), `focus` (ixtiyoriy)
- 200: `{"notes": {"title", "summary", "key_points", "terms", "conclusion"}, "usage", "document_id"}`
- PDF Claude'ga to'g'ridan-to'g'ri yuboriladi; Word fayldan matn ajratiladi.
  Javob **JSON schema** bilan qat'iy shaklda olinadi (structured output). Asl fayl
  `document_files` jadvalida saqlanadi.
- Xatolar: 413 `file_too_large`, 415 `unsupported_type`, 422 `empty_file` / `unreadable_file`.

**`POST /api/quiz`**
- Body: `{"topic": "Kasrlar", "count": 5}` yoki `{"material": "matn...", "count": 10}` (5 yoki 10)
- 200: `{"quiz": {"title", "questions": [{"question", "options" (4 ta), "answer_index", "explanation"}]}, "usage"}`
- Server 4 ta variantsiz savollarni tashlab yuboradi.

**`POST /api/quiz/result`** — body `{"topic": "Kasrlar", "score": 4, "total": 5}` → 201.

**`POST /api/cards`** — body `{"topic": "...", "count": 10}` (10, 15 yoki 20) → 201 `{"deck": {"id", "title", "total"}, "usage"}`

**`POST /api/cards/review`** — body `{"card_id": 31, "grade": "good"}`
(`again` | `hard` | `good` | `easy`) → `{"interval_days": 3, "due_at": "..."}`.
Takrorlash algoritmi (SM-2 ga o'xshash): `CardsController.schedule` — qanchalik yaxshi
eslasangiz, keyingi takrorlash shunchalik kech keladi (1 → 3 → 8 kun...).

---

## 4. Natijalar, arxiv, profil

Fayllar: `account/ProgressController.java`, `ArchiveController.java`, `ProfileController.java`

| Metod | Endpoint | | Nima qiladi |
|---|---|---|---|
| GET | `/api/progress` | 🔒 | Statistika: testlar, kuchli/zaif mavzular, kartochkalar, faollik |
| GET | `/api/profile` | 🔒 | Hisob, obuna (Pro qachongacha), to'lovlar tarixi, hisoblagichlar |
| GET | `/api/archive` | 🔒 | Saqlangan suhbatlar va fayllar ro'yxati |
| GET | `/api/archive/conversation?id=N` | 🔒 | Bitta suhbat, barcha xabarlari bilan |
| DELETE | `/api/archive/conversation?id=N` | 🔒 | Suhbatni o'chirish |
| GET | `/api/archive/document?id=N` | 🔒 | Bitta fayl konspekti |
| DELETE | `/api/archive/document?id=N` | 🔒 | Faylni va konspektni o'chirish |
| GET | `/api/archive/file?id=N` | 🔒 | Asl faylni yuklab olish |

- Har bir so'rov SQL'da `WHERE ... AND user_id = ?` bilan cheklangan: boshqa odamning
  ma'lumotini so'rasangiz **404** keladi (403 emas — mavjudligini ham bildirmaydi).
- `id` raqam bo'lmasa — 400 `invalid_id`.
- `/api/progress` dagi "ketma-ket kunlar" Toshkent vaqti bo'yicha hisoblanadi.

---

## 5. To'lovlar

Fayllar: `payments/CheckoutController.java`, `PaymeController.java`,
`ClickController.java`, `UzumController.java`, `PaymentService.java`

| Metod | Endpoint | | Nima qiladi |
|---|---|---|---|
| GET | `/api/checkout` | 🔒 | Narx, qaysi to'lov tizimlari yoqilgan, oxirgi to'lov holati |
| POST | `/api/checkout` | 🔒 | To'lovni boshlash → to'lov sahifasi manzili |
| POST | `/api/payme` | 🏦 | Payme serveri chaqiradi (JSON-RPC) |
| POST | `/api/click/prepare` | 🏦 | Click: 1-qadam, buyurtmani tekshirish |
| POST | `/api/click/complete` | 🏦 | Click: 2-qadam, to'lov yakuni → Pro beriladi |
| POST | `/api/uzum/callback` | 🏦 | Uzum xabari → server Uzum'dan holatni o'zi so'raydi |

**`POST /api/checkout`** — body `{"provider": "payme"}` (`payme` | `click` | `uzum`)
→ 200 `{"url": "https://checkout.paycom.uz/..."}`. `payments` jadvalida `created` holatdagi
yozuv paydo bo'ladi. Kalitlar qo'yilmagan bo'lsa — 503 `provider_not_configured`.

**To'lov qanday yakunlanadi:** talaba to'lov sahifasida pul to'laydi → to'lov tizimining
**serveri** bizning endpointimizga xabar beradi → `PaymentService.markPaid` → `user_plans.pro_until`
30 kunga uzayadi (ikki to'lov = 60 kun).

**Payme** — bitta manzil, metod nomi body ichida (JSON-RPC 2.0):
`{"id": 1, "method": "CreateTransaction", "params": {...}}`.
Metodlar: `CheckPerformTransaction` (to'lash mumkinmi), `CreateTransaction` (yaratish),
`PerformTransaction` (pul tushdi → Pro), `CancelTransaction` (bekor / qaytarish → Pro olinadi),
`CheckTransaction` (holat), `GetStatement` (hisobot). Tekshiruv: `Authorization: Basic` sarlavhasi
(`Paycom:PAYME_KEY`). Summa **tiyin**da (49 000 so'm = 4 900 000).

**Click** — form ma'lumotlari, har birida `sign_string` = MD5 imzo. Imzo noto'g'ri bo'lsa `-1`.

**Uzum** — xabar imzolanmagan, shuning uchun unga ishonilmaydi: server Uzum API'sidan
(`getOrderStatus`) haqiqiy holatni o'zi so'raydi va faqat `COMPLETED` bo'lsa Pro beradi.

Bir xil xabar ikki marta kelsa ham Pro ikki marta qo'shilmaydi (idempotentlik).

---

## 6. Umumiy

Fayllar: `account/SiteController.java`, `web/PagesController.java`

| Metod | Endpoint | | Nima qiladi |
|---|---|---|---|
| GET | `/api/config` | 🔓 | `{"google": true, "passwordReset": false}` — qaysi tugmalar ko'rinadi |
| POST | `/api/contact` | 🔓 | Bosh sahifadagi aloqa formasi → `contact_messages` jadvali |
| GET | `/` | 🔓 | Bosh sahifa (`index.html`) |
| GET | `/{sahifa}` | 🔓 | `.html` siz manzil: `/login` → `login.html` |
| GET | (yo'q manzil) | 🔓 | 404 sahifa (API uchun JSON `{"error": "not_found"}`) |

---

## 7. Har bir so'rovda ishlaydigan himoyalar

`web/WebFilters.java` — controller'dan **oldin** ishlaydi:
1. **Xavfsizlik sarlavhalari** — `X-Frame-Options: DENY` (saytni boshqa saytga yashirincha
   joylab bo'lmaydi), `X-Content-Type-Options: nosniff` va boshqalar.
2. **Origin tekshiruvi (CSRF)** — o'zgartiradigan so'rov (POST/DELETE) boshqa saytdan kelsa → 403.
   To'lov tizimlari manzillari bundan mustasno.
3. **Qurilma cookie** (`eduai_did`) — bepul urinishlarni qurilma bo'yicha hisoblash uchun.

Limitlar `"rateLimit"` jadvalida (`auth/RateLimiter.java`): ro'yxatdan o'tish — tarmoqdan
soatiga 5, kirish — 10 daqiqada 30, parolni tiklash so'rovi — 15 daqiqada 3, aloqa formasi — soatiga 5.

---

## 8. O'zingiz sinab ko'ring

Serverni kompyuterda ishga tushiring (`README.md` dagi buyruq), keyin PowerShell'da:

```powershell
# GET — hamma uchun ochiq endpoint
Invoke-RestMethod http://localhost:8080/api/config

# POST — ro'yxatdan o'tish; cookie $s ichida saqlanadi
$body = @{ name = "Test"; email = "test@example.com"; password = "parol12345" } | ConvertTo-Json
Invoke-RestMethod http://localhost:8080/api/auth/sign-up/email -Method Post -ContentType "application/json" -Body $body -SessionVariable s

# 🔒 endpoint — kirgandan keyin (cookie bilan)
Invoke-RestMethod http://localhost:8080/api/profile -WebSession $s

# Cookie'siz — 401 xatosini ko'rasiz
Invoke-RestMethod http://localhost:8080/api/profile
```

Brauzerda ham ko'rish mumkin: sahifada **F12 → Network** oynasini oching va biror tugmani
bosing — qaysi endpoint, qaysi metod bilan chaqirilgani, nima yuborilgani va qanday javob
kelgani ko'rinadi.

Yangi endpoint qo'shish uchun: controller sinfida `@GetMapping("/api/...")` yoki
`@PostMapping(...)` bilan metod yozing; kirish shart bo'lsa `AuthUser user` parametrini qo'shing;
`src/test/java` da test yozing va `.\mvnw.cmd test` bilan tekshiring.
