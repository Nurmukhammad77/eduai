> **Yangilanish (29-noyabr):** server Java (Spring Boot) ga ko‘chirildi — `server/README.md`.
> Quyidagi ro‘yxat eski Netlify versiyasi uchun; Java versiyasi boshqa hostingga yuklanadi.

# Keyingi yuklash (Netlify kreditlari yangilangach)

Kreditlar yangilangach **bitta** yuklash bilan quyidagilar saytga chiqadi:

1. **Pro kunlik chegara** — Pro'da barcha AI vositalari uchun jami kuniga 30 ta so'rov
   (Toshkent vaqti bo'yicha har kuni yangilanadi). Sonni o'zgartirish: Netlify'da
   `PRO_DAILY_LIMIT` o'zgaruvchisi + sahifalardagi "30" matnlari (`tools/*.mjs`, `public/index.html`).
2. **Parolni unutdim** — `forgot.html`, `reset.html`, kirish sahifasidagi havola.
   Ishga tushishi uchun Netlify → Environment variables:
   - `SMTP_USER` = Gmail manzilingiz
   - `SMTP_PASS` = Gmail "App password" (Google hisobi → Xavfsizlik → 2 bosqichli tasdiqlash → App passwords)
   Kalitlar qo'yilmasa, sahifa "hozircha ishlamaydi" deb ko'rsatadi — sayt buzilmaydi.
3. **"Cheksiz" so'zlari olib tashlandi** — narxlar, Pro sahifasi, Imkoniyatlar jadvali, shartlar.
4. **Kompyuterdagi nusxada kirish** — aniq xabar va haqiqiy saytga havola.
5. **Bepul limit himoyasi** (faqat bepul rejimga ta'sir qiladi, Pro'ga emas):
   - bitta brauzer (qurilma cookie'si) — jami 3 ta bepul so'rov, nechta hisob ochilmasin (`FREE_DEVICE_LIMIT`);
   - tasdiqlanmagan email hisoblar — bitta tarmoqdan kuniga 20 ta bepul so'rov (`FREE_IP_DAILY`);
     Google hisoblar bu chegaradan ozod;
   - butun bepul rejim — kuniga 300 ta so'rov, AI xarajatining qat'iy shifti (`FREE_GLOBAL_DAILY`);
   - ro'yxatdan o'tish — bitta tarmoqdan soatiga 5 ta hisob; chegaralar endi bazada saqlanadi.
   Yangi migratsiya: `20261128090000_free_abuse_guard.sql` (yuklashda o'zi qo'llanadi).
6. **Xato tuzatildi:** AI xatosida urinish qaytarilmay, so'rov 500 bilan yiqilardi — endi qaytariladi.
7. Maxfiylik siyosatiga qurilma belgisi haqida qo'shildi.
8. **Professional ko'rinish va SEO:**
   - bosh sahifada ☰ menyu va "Aloqa" ishlamas edi (site.js ulanmagan) — tuzatildi;
   - telefonda (375px) sarlavha sig'may "Bepul boshlash" kesilardi — "Kirish" ☰ menyuga o'tdi;
   - bosh sahifaga "Ko'p so'raladigan savollar" bo'limi;
   - aloqa formasi endi sahifaning o'zida o'zbekcha "Rahmat, yuborildi" deydi;
   - Telegram/Facebook ulashish rasmi, canonical, sitemap.xml, robots.txt, 404 sahifa,
     telefon ikonkasi, Google uchun tuzilgan ma'lumot (JSON-LD);
   - xavfsizlik sarlavhalari (`netlify.toml`).

Yuklashdan oldin testlar (`tools/tests`) — hammasi o'tgan:
`test-free-guard.mjs`, `test-limit-reset.mjs`, `test-archive.mjs`, `test-payme-click.mjs`, `test-uzum.mjs` (91 ta tekshiruv).

Yuklagandan keyin tekshirish:
- Bosh sahifa, Imkoniyatlar, Pro sahifasida "Kuniga 30 tagacha" yozuvlari
- Kirish → "Parolni unutdingizmi?" → (SMTP qo'yilgan bo'lsa) xat keladi → yangi parol
- AI Teacher'ga savol → javob keladi
- Telegram'da sayt havolasini yuboring → rasmli ko'rinish chiqadi
- https://eduai-uz.netlify.app/yoq-sahifa → o'zbekcha 404 sahifa
- Bosh sahifadagi aloqa formasini yuboring → Netlify → Forms'da xabar paydo bo'ladi
- Brauzer DevTools → Application → Cookies: `eduai_did` paydo bo'lgan
- Bir brauzerda yangi hisob ochib so'rov yuborish → "Bu qurilmada bepul urinishlar allaqachon ishlatilgan"
