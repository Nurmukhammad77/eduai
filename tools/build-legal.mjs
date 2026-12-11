// Builds privacy.html and terms.html from the header/footer of features.html.
import { readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";

const dir = process.argv[2];
const src = readFileSync(join(dir, "features.html"), "utf8");

const header = src
  .slice(src.indexOf("  <!-- ============ HEADER ============ -->"), src.indexOf("  <main>"))
  .replace(' aria-current="page"', "");
const footer = src.slice(src.indexOf("  <!-- ============ FOOTER ============ -->"), src.indexOf("</body>"));

const UPDATED = "2026-yil 11-dekabr";

const page = (file, title, description, body) =>
  writeFileSync(
    join(dir, file),
    `<!doctype html>
<html lang="uz">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>${title} — EDUAI</title>
  <meta name="description" content="${description}">
  <link rel="icon" href="assets/favicon.svg" type="image/svg+xml">
  <link rel="preconnect" href="https://fonts.googleapis.com">
  <link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
  <link href="https://fonts.googleapis.com/css2?family=Plus+Jakarta+Sans:wght@600;700;800&family=Inter:wght@400;500;600;700&display=swap" rel="stylesheet">
  <link rel="stylesheet" href="css/style.css">
  <script src="js/theme.js"></script>
  <script src="js/site.js" defer></script>
</head>
<body>

${header}  <main>
    <section class="legal-section">
      <div class="container">
        <article class="legal">
          <h1>${title}</h1>
          <p class="legal-date">Oxirgi yangilanish: ${UPDATED}</p>
${body}
        </article>
      </div>
    </section>
  </main>

${footer}</body>
</html>
`,
  );

page(
  "privacy.html",
  "Maxfiylik siyosati",
  "EDUAI qaysi ma’lumotlarni yig‘adi, ulardan qanday foydalanadi va qanday himoya qiladi.",
  `
          <p>Ushbu siyosat EDUAI platformasi qaysi ma’lumotlarni yig‘ishi, ulardan qanday foydalanishi va qanday himoya qilishini tushuntiradi.</p>

          <h2>1. Qaysi ma’lumotlarni yig‘amiz</h2>
          <ul>
            <li><strong>Hisob ma’lumotlari:</strong> ismingiz, email manzilingiz va parolingiz. Parol ochiq holda emas, faqat shifrlangan (xeshlangan) ko‘rinishda saqlanadi.</li>
            <li><strong>Google orqali kirsangiz:</strong> Google bergan ismingiz, email manzilingiz, profil rasmingiz va Google hisobingiz identifikatori. Google parolingizni biz hech qachon ko‘rmaymiz.</li>
            <li><strong>O‘qish ma’lumotlari:</strong> AI funksiyalaridan foydalanish soni, test natijalari (mavzu va ball), siz yaratgan kartochkalar va ularni takrorlash tarixi.</li>
            <li><strong>Arxiv:</strong> AI Teacher’ga bergan savollaringiz va olgan javoblaringiz, Smart PDF’ga yuklagan fayllaringiz va ularning konspektlari.</li>
            <li><strong>To‘lov ma’lumotlari:</strong> to‘lov usuli (Payme, Click yoki Uzum Bank), summa, sana va holat. Karta raqamingiz bizga kelmaydi — uni faqat to‘lov tizimi ko‘radi.</li>
            <li><strong>Texnik ma’lumotlar:</strong> kirish sessiyasi uchun cookie, shuningdek xavfsizlik maqsadida sessiya bilan birga IP manzil va brauzer turi. Har bir AI so‘rovi bilan birga qurilma belgisi va tarmoq manzili ham saqlanadi — bu bepul urinishlarni ko‘p hisob ochib suiiste’mol qilishning oldini olish uchun.</li>
            <li><strong>Aloqa formasi:</strong> ismingiz, telefon yoki emailingiz va xabaringiz.</li>
          </ul>

          <h2>2. Ma’lumotlardan qanday foydalanamiz</h2>
          <ul>
            <li>Hisobingizni yaratish va unga xavfsiz kirishni ta’minlash.</li>
            <li>AI funksiyalarini ishlatish: savollarga javob, konspekt, test va kartochkalar tayyorlash.</li>
            <li>Bepul foydalanish limitini hisoblash va natijalaringiz statistikasini ko‘rsatish.</li>
            <li>Murojaatlaringizga javob berish.</li>
          </ul>
          <p>Ma’lumotlaringizni sotmaymiz va reklama uchun boshqalarga bermaymiz.</p>

          <h2>3. AI va yuklangan fayllar</h2>
          <p>Savollaringiz, kiritgan matnlaringiz va yuklagan fayllaringiz javob tayyorlash uchun Anthropic kompaniyasining Claude modeliga yuboriladi. So‘rovlar Claude’ga Experiential Labs AI shlyuzi (gateway) orqali yetkaziladi. Ular faqat javob tayyorlash uchun ishlatiladi.</p>
          <ul>
            <li>AI Teacher suhbatlaringiz, yuklagan fayllaringiz (PDF, Word, matn) va ularning konspektlari sizning <strong>Arxiv</strong> bo‘limingizda saqlanadi, shunda ularga keyin qaytishingiz mumkin.</li>
            <li>Yuklagan asl faylingiz 30 kun saqlanadi (eng ko‘pi bilan oxirgi 20 ta fayl), so‘ng o‘chiriladi; uning konspekti esa Arxivda qoladi.</li>
            <li>Arxivdagi istalgan suhbat yoki faylni o‘zingiz istalgan vaqtda o‘chirishingiz mumkin; o‘chirilgan fayl serverimizdan ham o‘chiriladi.</li>
            <li>Siz yaratgan kartochkalar va test natijalari hisobingizda saqlanadi.</li>
          </ul>

          <h2>4. Ma’lumotlar qayerda saqlanadi va kimlar bilan ulashiladi</h2>
          <p>Xizmatni ishlatish uchun quyidagi provayderlardan foydalanamiz:</p>
          <ul>
            <li><strong>Render</strong> — sayt va server hostingi (Germaniya, Frankfurt).</li>
            <li><strong>Neon</strong> — ma’lumotlar bazasi (PostgreSQL) va yuklangan fayllar (Germaniya, Frankfurt).</li>
            <li><strong>Anthropic</strong> — AI javoblarini tayyorlash (AQSh).</li>
            <li><strong>Experiential Labs</strong> — AI so‘rovlarini Anthropic’ga yetkazuvchi shlyuz. So‘rovlar xizmat ko‘rsatish va xavfsizlik uchun ularning qoidalariga ko‘ra qisqa muddat saqlanishi mumkin.</li>
            <li><strong>Brevo</strong> — xizmat xatlarini yuborish, masalan parolni tiklash xati (Yevropa Ittifoqi).</li>
            <li><strong>Payme, Click, Uzum Bank</strong> — Pro obuna to‘lovlarini qabul qilish (siz tanlagan tizim).</li>
            <li><strong>Google</strong> — agar Google orqali kirishni tanlasangiz; shuningdek sayt shriftlari Google Fonts orqali yuklanadi.</li>
          </ul>
          <p>Qonun talab qilgan hollardan tashqari ma’lumotlaringizni boshqa uchinchi tomonlarga bermaymiz.</p>

          <h2>5. Cookie fayllar</h2>
          <p>Faqat ikkita zarur cookie’dan foydalanamiz: hisobingizga kirgan holda qolishingiz uchun sessiya cookie’si va bepul urinishlar bir qurilmada qayta-qayta olinmasligi uchun qurilma belgisi (tasodifiy raqam, unda shaxsingiz haqida hech narsa yo‘q). Ko‘rinish tanlovingiz (yorug‘ yoki qorong‘i rejim) faqat brauzeringizda saqlanadi. Reklama yoki kuzatuv cookie’lari ishlatilmaydi.</p>

          <h2>6. Saqlash muddati</h2>
          <p>Ma’lumotlaringiz hisobingiz mavjud ekan saqlanadi. Arxivdagi suhbat va fayllar siz ularni o‘chirguningizcha saqlanadi. Hisob o‘chirilganda unga bog‘liq barcha ma’lumotlar (arxiv, natijalar, kartochkalar, sessiyalar) ham o‘chiriladi. To‘lovlar haqidagi yozuvlar qonunchilik talab qilgan muddat davomida saqlanishi mumkin.</p>

          <h2>7. Sizning huquqlaringiz</h2>
          <p>Profil sahifasida ismingizni o‘zgartirishingiz, Arxiv bo‘limida esa suhbat va fayllaringizni o‘chirishingiz mumkin. Boshqa ma’lumotlarni ko‘rish, tuzatish yoki hisobingizni butunlay o‘chirishni so‘rash uchun <a href="index.html#aloqa">aloqa formasi</a> orqali murojaat qiling.</p>

          <h2>8. Voyaga yetmaganlar</h2>
          <p>Agar siz 16 yoshdan kichik bo‘lsangiz, xizmatdan ota-onangiz yoki vasiyingiz roziligi bilan foydalaning.</p>

          <h2>9. O‘zgarishlar</h2>
          <p>Ushbu siyosatni vaqti-vaqti bilan yangilashimiz mumkin. Muhim o‘zgarishlar haqida saytda xabar beramiz. Yangilangan sana sahifa boshida ko‘rsatiladi.</p>

          <h2>10. Aloqa</h2>
          <p>Maxfiylik bo‘yicha savollar uchun <a href="index.html#aloqa">aloqa formasi</a> orqali yozing.</p>`,
);

page(
  "terms.html",
  "Foydalanish shartlari",
  "EDUAI platformasidan foydalanish shartlari.",
  `
          <p>EDUAI platformasidan foydalanish orqali siz quyidagi shartlarga rozilik bildirasiz.</p>

          <h2>1. Xizmat haqida</h2>
          <p>EDUAI — o‘qishga yordam beruvchi AI platformasi: AI Teacher, Smart PDF, AI Test Generator, Smart Flashcards va Progress Analytics.</p>

          <h2>2. Hisob</h2>
          <ul>
            <li>Ro‘yxatdan o‘tishda to‘g‘ri ma’lumot kiriting.</li>
            <li>Parolingizni boshqalarga bermang. Hisobingizdagi harakatlar uchun o‘zingiz javobgarsiz.</li>
            <li>Bir kishi bepul limitdan qayta-qayta foydalanish uchun ko‘p hisob ochmasligi kerak.</li>
          </ul>

          <h2>3. Bepul foydalanish va Pro obuna</h2>
          <p>Har bir yangi hisob AI funksiyalaridan jami 3 marta bepul foydalanishi mumkin. Ko‘proq foydalanish uchun Pro obuna mavjud (barcha AI vositalari uchun jami kuniga 30 tagacha so‘rov); amaldagi narx saytdagi “Narxlar” bo‘limida ko‘rsatiladi.</p>

          <h2>4. AI javoblari</h2>
          <ul>
            <li>AI javoblari, konspektlar, testlar va kartochkalar avtomatik yaratiladi va ba’zan xato bo‘lishi mumkin. Muhim ma’lumotlarni darslik yoki o‘qituvchingiz bilan tekshiring.</li>
            <li>EDUAI o‘qishga yordamchi vosita bo‘lib, o‘qituvchi yoki rasmiy ta’lim manbalarining o‘rnini bosmaydi.</li>
            <li>Imtihon va nazorat ishlarida ruxsat etilmagan holda foydalanmang.</li>
          </ul>

          <h2>5. Siz yuklagan materiallar</h2>
          <p>Faqat o‘zingizga tegishli yoki foydalanishga huquqingiz bor fayllarni yuklang. Shaxsiy hujjatlar, parollar yoki boshqalarning maxfiy ma’lumotlarini yuklamang.</p>

          <h2>6. Taqiqlangan foydalanish</h2>
          <ul>
            <li>Qonunga zid, haqoratli yoki zararli kontent yaratish.</li>
            <li>Xizmatni buzishga, cheklovlarni chetlab o‘tishga yoki boshqalarning hisobiga kirishga urinish.</li>
            <li>Xizmatdan avtomatlashtirilgan dasturlar orqali ommaviy foydalanish.</li>
          </ul>

          <h2>7. Xizmatni o‘zgartirish va to‘xtatish</h2>
          <p>Xizmat funksiyalarini yaxshilash maqsadida o‘zgartirishimiz mumkin. Shartlar buzilgan taqdirda hisobni cheklash yoki to‘xtatish huquqini saqlab qolamiz.</p>

          <h2>8. Javobgarlik</h2>
          <p>Xizmat “boricha” taqdim etiladi. Biz uni barqaror ishlashi uchun harakat qilamiz, lekin uzluksiz va xatosiz ishlashini kafolatlay olmaymiz.</p>

          <h2>9. Maxfiylik</h2>
          <p>Ma’lumotlaringiz qanday ishlatilishi <a href="privacy.html">Maxfiylik siyosati</a>da tushuntirilgan.</p>

          <h2>10. O‘zgarishlar va aloqa</h2>
          <p>Ushbu shartlar yangilanishi mumkin; yangilangan sana sahifa boshida ko‘rsatiladi. Savollar uchun <a href="index.html#aloqa">aloqa formasi</a> orqali yozing.</p>`,
);

console.log("wrote privacy.html, terms.html");
