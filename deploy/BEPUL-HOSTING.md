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
