# EDUAI yordamchi skriptlar

Sahifalarni qayta yaratish (`web` papkasidan ishga tushiring):

- `node tools/build-pages.mjs public` — kirgandan keyingi sahifalar (app, teacher, pdf, quiz, cards, progress, pro, archive, profile)
- `node tools/build-marketing.mjs public` — features.html va about.html
- `node tools/build-legal.mjs public` — privacy.html va terms.html
- `node tools/apply-seo.mjs public` — **eng oxirida** ishga tushiring: barcha sahifalarga SEO va ulashish teglari, `sitemap.xml`, `robots.txt`. O‘z domeningizga o‘tganda skript boshidagi `SITE` ni o‘zgartiring.

Ulashish rasmi: `public/assets/og.png` (1200×630), telefon ikonkasi: `public/assets/apple-touch-icon.png`.

Testlar (`tools/tests`): mahalliy test bazasida (`@netlify/database-dev`) to'lov, arxiv va profil tekshiruvlari.
Ishga tushirish uchun loyiha nusxasida `npm install` va `npm install @netlify/database-dev` kerak.

**Server endi Java (Spring Boot) da: `server/` papkasi — qo‘llanma: `server/README.md`.**
Eski Netlify versiyasi (`netlify/`, `tools/tests/*.mjs`) Java server ishga tushguncha saqlanadi.
Kontaktlar: `public/js/site.js` boshidagi `EDUAI_CONTACT`.
