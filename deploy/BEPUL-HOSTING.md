# EDUAI'ni bepul serverga joylashtirish (Render + Neon)

**Render** — Java serverni bepul ishga tushiradi. **Neon** — bepul PostgreSQL baza.
**GitHub** — kod shu yerda turadi; Render kodni shu yerdan oladi.
Uchalasi ham karta so'ramaydi.

## Bepul tarifning cheklovlari (bilib qo'ying)

| | |
|---|---|
| Uxlab qolish | 15 daqiqa hech kim kirmasa server "uxlaydi". Keyingi tashrif buyuruvchi **1 daqiqagacha** kutadi |
| Xotira | 512 MB (sinab ko'rildi: EDUAI ~250 MB ishlatadi) |
| Baza | Neon: 1 GB — minglab foydalanuvchiga yetadi |
| Joylashuv | Frankfurt (Germaniya). Sinov uchun yaxshi; rasmiy ishga tushirishda O'zbekistondagi VPS kerak (qonun) |
| **AI** | **Bepul emas.** Claude javoblari uchun `ANTHROPIC_API_KEY` kerak (console.anthropic.com, pullik). Kalitsiz sayt ishlaydi, lekin AI vositalari "AI xizmati hozircha sozlanmagan" deydi |

---

## 1-qadam. GitHub (5 daqiqa)

1. https://github.com da hisob oching (bor bo'lsa — kiring).
2. Yuqori o'ngdagi **+** → **New repository**.
3. Nomi: `eduai`. **Private** ni tanlang (kod faqat sizga ko'rinadi).
4. README, .gitignore, license — **hech narsa qo'shmang** (bo'sh qolsin).
5. **Create repository** → sahifadagi manzilni (`https://github.com/SIZNING-NOMINGIZ/eduai.git`) menga yozing.

➡ Kodni GitHub'ga **men** yuklayman. Birinchi marta brauzerda GitHub'ga kirish oynasi ochiladi — o'zingiz kirasiz.

## 2-qadam. Neon baza (5 daqiqa)

1. https://neon.com → **Sign up** (GitHub bilan kirish qulay).
2. **Create project**: nomi `eduai`, region **AWS Europe Central 1 (Frankfurt)**.
3. Project ochilgach: **Connect** tugmasi.
   - **Connection pooling** ni **o'chiring** (manzilda `-pooler` bo'lmasin).
   - Ko'rsatilgan manzilni nusxalang: `postgresql://...neon.tech/neondb?sslmode=require...`
4. Bu manzilni **chatga yozmang** — unda parol bor. 3-qadamda Render'ga qo'yasiz.

## 3-qadam. Render (10 daqiqa)

1. https://render.com → **Get Started** → **GitHub bilan kiring**, `eduai` repozitoriyasiga ruxsat bering.
2. **New +** → **Blueprint** → `eduai` repozitoriyasini tanlang.
   Render `render.yaml` faylini o'qib, `eduai` xizmatini (Free) ko'rsatadi.
3. So'raladigan qiymatlar:
   - `DATABASE_URL` — Neon'dan nusxalagan manzil
   - `ANTHROPIC_API_KEY` — hozircha bo'sh qoldirsa bo'ladi
4. **Apply** → birinchi yig'ish 5–10 daqiqa (Logs'da jarayon ko'rinadi).
5. Tayyor bo'lgach yuqorida manzil: `https://eduai-xxxx.onrender.com` — oching.

## 4-qadam. Tekshiring

- Bosh sahifa ochiladi (uxlab qolgan bo'lsa — 1 daqiqa kuting)
- Ro'yxatdan o'ting → bosh panel → Profil
- `/yoq-sahifa` → o'zbekcha 404

## Keyin: yangilash

Kodda o'zgartirish bo'lsa — menga ayting: men GitHub'ga yuklayman, Render **o'zi** yangilaydi
(`autoDeploy: true`). Hech narsa bosish shart emas.

## Qo'shimcha sozlamalar (Render → eduai → Environment)

| Kalit | Nima uchun |
|---|---|
| `ANTHROPIC_API_KEY` | AI vositalari |
| `BREVO_API_KEY`, `MAIL_FROM` | "Parolni unutdim" xatlari. Render bepul tarifda Gmail (SMTP) portlarini bloklaydi, shuning uchun xatlar Brevo orqali yuboriladi (kuniga 300 ta bepul). `MAIL_FROM` — Brevo'da tasdiqlangan email |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | Google bilan kirish. Google Console'da redirect URI: `https://eduai-xxxx.onrender.com/api/auth/callback/google` |
| `CONTACT_EMAIL` | Aloqa formasidagi xabarlar emailga ham kelsin |
| `ADMIN_EMAILS` | Sizning Gmail manzilingiz — `/admin` panelini faqat siz ko'rasiz (Google orqali kirgan bo'lishingiz kerak) |

Kalit qo'shilgach Render serverni o'zi qayta ishga tushiradi.

## Bitta tekshiruv (bir necha kundan keyin)

Bepul urinishlar himoyasi foydalanuvchining tarmoq manziliga qaraydi. Render orqali to'g'ri
kelayotganini tekshirish: Neon → **SQL Editor**:

```sql
SELECT ip, count(*) FROM ai_usage GROUP BY ip ORDER BY 2 DESC;
```

Agar hamma so'rovlarda **bir xil** ip bo'lsa — menga ayting, bitta sozlama qo'shamiz
(`CLIENT_IP_HEADER`). Har xil bo'lsa — hammasi joyida.

---

## AI modeli (narx)

| Kalit | Qiymat | Izoh |
|---|---|---|
| `AI_MODEL` | `claude-haiku-5-5` | Eng arzon (tavsiya). Bo'lmasa `claude-sonnet-5-5` yoki `claude-opus-5-5` |
| `AI_MODEL_PDF`, `AI_MODEL_TEACHER`, `AI_MODEL_QUIZ`, `AI_MODEL_CARDS` | model nomi | Faqat bitta vositani boshqa modelga o'tkazish (masalan PDF'ni Sonnet'ga) |

### Experiential Labs orqali (hozirgi usul)

AI so'rovlari Anthropic'ga to'g'ridan-to'g'ri emas, Experiential Labs shlyuzi orqali boradi.
Kod o'zgarmaydi, faqat Render → Environment'da:

| Kalit | Qiymat |
|---|---|
| `ANTHROPIC_API_KEY` | platform.experientiallabs.ai → API keys dagi `xpl_...` kalit |
| `ANTHROPIC_BASE_URL` | `https://api.experientiallabs.ai` |
| `AI_MODEL` | `claude-haiku-5-5` |

- AI xarajati Experiential hisobidagi kreditdan yechiladi: balansni kuzatib turing.
- Ularning sozlamalarida **no training** ("require_no_training") ni yoqib qo'ying: o'quvchi matnlari AI o'qitishga ketmasin.
- Anthropic'ning o'z kalitiga qaytish: `ANTHROPIC_BASE_URL` ni o'chiring va `ANTHROPIC_API_KEY` ga `sk-ant-...` kalitni qo'ying.

## Testlar va yangilanish

Har safar GitHub'ga yangi kod yuklanganda GitHub 30 ta testni o'zi ishlatadi (GitHub → repo → **Actions** → "Tests").
Render saytni **faqat testlar o'tsa** yangilaydi (`autoDeployTrigger: checksPass`).
Sayt yangilanmasa — Actions'da qizil ❌ bor-yo'qligini qarang.

## Haftalik zaxira nusxa (bir marta sozlanadi)

1. GitHub → `eduai` repo → **Settings** → **Secrets and variables** → **Actions** → **New repository secret**:
   - `DATABASE_URL` — Neon manzili (Render'dagi bilan bir xil)
   - `BACKUP_PASSWORD` — o'zingiz o'ylagan uzun parol. **Uni yo'qotmang** — busiz zaxirani ochib bo'lmaydi.
2. Tekshirish: **Actions** → **Database backup** → **Run workflow**. Yashil ✅ bo'lsa, run ichida **Artifacts** da shifrlangan fayl turadi.
3. Keyin har yakshanba 03:00 da o'zi ishlaydi, nusxalar 90 kun saqlanadi.

**Tiklash** (kerak bo'lib qolsa, men bilan birga qiling): Artifacts'dan faylni yuklab olish →
`gpg --decrypt eduai-SANA.dump.gpg > eduai.dump` → `pg_restore --no-owner --clean -d "NEON_MANZIL" eduai.dump`.

## Sayt ishlashini kuzatish (UptimeRobot, bepul)

1. https://uptimerobot.com → bepul ro'yxatdan o'ting.
2. **New monitor** → turi **HTTP(s)** → URL: `https://eduai-g0nz.onrender.com/api/config` → interval **5 minutes** → **Create**.
3. Sayt ishlamay qolsa, emailingizga xabar keladi. Shu tekshiruv saytni "uxlab qolishdan" ham saqlaydi
   (bitta xizmat butun oy ishlasa ~720 soat — Render'ning bepul 750 soati ichida).

## Avtomatik ishlar (serverning o'zi)

- Har 6 soatda: muddati o'tgan sessiya va tokenlarni tozalash; Pro'si 3 kun ichida tugaydiganlarga eslatma xati.
- To'lov o'tishi bilan: foydalanuvchiga "to'lov qabul qilindi" xati.
- Admin panelda: kunlik tashriflar, yangi foydalanuvchilar, eng ko'p ochilgan sahifalar (shaxsiy ma'lumotsiz).

## Eski Netlify sayti

Netlify kreditlari yangilanganda `deploy/netlify-redirect` papkasini eski Netlify loyihasiga yuklaymiz —
`eduai-uz.netlify.app` dagi har bir sahifa yangi saytga yo'naltiriladi.
