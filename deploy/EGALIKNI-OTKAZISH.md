# EDUAI egaligini boshqa odamga o'tkazish (sotish)

Sayt bitta joyda emas — bir nechta xizmatda turadi. Sotishda **har birini** yangi egaga o'tkazish kerak.
Quyidagi ro'yxat bo'yicha boring va har birini belgilab chiqing.

## Eng muhim maslahat (hozirdan)

Barcha xizmatlarni **shaxsiy Gmail'ingizga emas, alohida biznes emailga** bog'lang
(masalan `eduai.owner@gmail.com`). Shunda sotishda ko'p narsani bitta email parolini
topshirish bilan o'tkazasiz, shaxsiy pochtangiz esa sizda qoladi.

## 1. Admin panel (5 daqiqa)

1. Render → `eduai` → **Environment** → `ADMIN_EMAILS` qiymatini yangi egasining emailiga almashtiring
   (vaqtincha ikkalasini vergul bilan yozish mumkin: `siz@gmail.com,yangi@gmail.com`) → **Save and deploy**.
2. Yangi ega saytga shu email bilan kiradi va emailini **tasdiqlaydi**:
   - Google orqali kirsa — avtomatik tasdiqlanadi;
   - email va parol bilan bo'lsa — kelgan "Emailni tasdiqlash" xatidagi tugmani bosadi
     (xat kelmasa: Profil → "Tasdiqlash xatini qayta yuborish").
3. Yangi ega `/admin` ni ochib ko'rgach, o'z emailingizni `ADMIN_EMAILS` dan olib tashlang.

## 2. Kod — GitHub

GitHub → `eduai` → **Settings** → pastda **Transfer ownership** → yangi egasining GitHub nomi.
Zaxira nusxalar uchun maxfiy sozlamalar (`DATABASE_URL`, `BACKUP_PASSWORD`) repo bilan birga o'tadi;
yangi ega `BACKUP_PASSWORD` ni o'zi almashtirsin (eski nusxalar eski parol bilan ochiladi — uni xavfsiz topshiring).

## 3. Server — Render

Render → **Workspace settings** → **Members** → yangi egani **Admin** qilib taklif qiling →
u qabul qilgach egalikni unga bering va o'zingiz chiqing.
(Yoki yangi ega o'z Render hisobida `render.yaml` bilan yangi xizmat ochadi va kalitlarni ko'chiradi.)

## 4. Baza — Neon

Neon → loyiha **Settings** → **Transfer project** (yangi egasining Neon tashkilotiga).
Foydalanuvchilar, to'lovlar va arxiv shu bazada — u bilan birga o'tadi.

## 5. Yangi ega o'zi oladigan kalitlar (Render → Environment'ga qo'yadi)

| Xizmat | Nima qiladi |
|---|---|
| AI (Experiential Labs yoki Anthropic) | o'z hisobini ochadi, `ANTHROPIC_API_KEY` ni (kerak bo'lsa `ANTHROPIC_BASE_URL` ni ham) almashtiradi (AI xarajati endi unga tushadi) |
| Brevo (xatlar) | o'z hisobi, `BREVO_API_KEY` va `MAIL_FROM` ni almashtiradi |
| Google bilan kirish | o'z Google Cloud loyihasida OAuth client ochadi, `GOOGLE_CLIENT_ID/SECRET` ni almashtiradi (yoki siz uni Google Cloud loyihangizga **Owner** qilib qo'shasiz) |
| UptimeRobot | o'z hisobida monitor qo'shadi |

## 6. To'lovlar (Payme / Click / Uzum)

Shartnomalar **YaTT yoki MChJ'ga** bog'langan:
- **MChJ'ni (kompaniyani) sotsangiz** — shartnomalar kompaniya bilan qoladi, kalitlar o'zgarmaydi.
- **Faqat saytni sotsangiz** — yangi ega o'z YaTT/MChJ'i nomiga yangi shartnoma tuzadi va kalitlarni almashtiradi.
  Eski shartnomalaringizni bekor qiling.

## 7. Domen

Registrator (masalan Eskiz.uz, aHOST) orqali domenni yangi egasi nomiga o'tkazish — registratorning
"domen egasini o'zgartirish" tartibi bo'yicha (pasport/hujjat so'ralishi mumkin).

## 8. Qonuniy jihat

Foydalanuvchilarning shaxsiy ma'lumotlari ham yangi egaga o'tadi. Sotishdan oldin yurist bilan
maslahatlashing: maxfiylik siyosatidagi egasi ma'lumotlarini yangilash va foydalanuvchilarga xabar berish kerak bo'lishi mumkin.

## Tekshirish (hammasi o'tgach)

- [ ] Yangi ega `/admin` ga kiradi, siz kira olmaysiz
- [ ] GitHub repo, Render xizmati, Neon loyihasi uning hisobida
- [ ] AI, xat, Google kirish, to'lov — uning kalitlari bilan ishlayapti (sinab ko'rsin)
- [ ] Domen uning nomida
