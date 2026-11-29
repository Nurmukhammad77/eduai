// Builds the public "Imkoniyatlar" (features.html) and "Biz haqimizda" (about.html) pages.
import { readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";

const dir = process.argv[2];

// Reuse the five feature illustrations from the current features page.
const old = readFileSync(join(dir, "features.html"), "utf8");
const art = old.match(/<svg viewBox="0 0 320 200"[\s\S]*?<\/svg>/g);
if (!art || art.length < 5) throw new Error("feature illustrations not found");
const [ART_TEACHER, ART_PDF, ART_QUIZ, ART_CARDS, ART_PROGRESS] = art;

const LOGO = `<svg viewBox="0 0 44 44" aria-hidden="true">
          <rect x="2" y="2" width="40" height="40" rx="11" fill="#2E4268"/>
          <path d="M9 16.5c3.6-1.3 7.2-1 13 1.6v14.4c-5.8-2.6-9.4-2.9-13-1.6z" fill="#fff"/>
          <path d="M35 16.5c-3.6-1.3-7.2-1-13 1.6v14.4c5.8-2.6 9.4-2.9 13-1.6z" fill="#fff" opacity=".72"/>
          <path d="M31 6.5l1.3 3.2 3.2 1.3-3.2 1.3-1.3 3.2-1.3-3.2-3.2-1.3 3.2-1.3z" fill="#F2E6D3"/>
        </svg>`;

const nav = (current) => {
  const link = (href, label, id) => `<a href="${href}"${current === id ? ' aria-current="page"' : ""}>${label}</a>`;
  return `      <nav class="nav-links" aria-label="Asosiy menyu">
        ${link("features.html", "Imkoniyatlar", "features")}
        ${link("index.html#narxlar", "Narxlar", "pricing")}
        ${link("about.html", "Biz haqimizda", "about")}
        <button type="button" data-contact aria-haspopup="dialog" aria-expanded="false">Aloqa</button>
      </nav>`;
};

const page = ({ file, current, title, description, body }) =>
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

  <!-- ============ HEADER ============ -->
  <header class="site-header">
    <div class="container nav">
      <a class="logo" href="index.html" aria-label="EDUAI — bosh sahifa">
        ${LOGO}
        <span>EDU<b>AI</b></span>
      </a>
${nav(current)}
      <div class="nav-actions">
        <a class="nav-login" href="login.html">Kirish</a>
        <a class="btn btn-primary btn-sm" href="signup.html">Bepul boshlash</a>
      </div>
    </div>
  </header>

  <main>
${body}
  </main>

  <!-- ============ FOOTER ============ -->
  <footer class="site-footer">
    <div class="container">
      <div class="footer-top">
        <a class="logo" href="index.html" aria-label="EDUAI — bosh sahifa">
          ${LOGO}
          <span>EDU<b>AI</b></span>
        </a>
        <nav class="footer-links" aria-label="Pastki menyu">
          <a href="features.html">Imkoniyatlar</a>
          <a href="index.html#narxlar">Narxlar</a>
          <a href="about.html">Biz haqimizda</a>
          <a href="index.html#aloqa">Aloqa</a>
        </nav>
      </div>
      <p class="copy">© 2026 EDUAI. Barcha huquqlar himoyalangan. · <a href="privacy.html">Maxfiylik siyosati</a> · <a href="terms.html">Foydalanish shartlari</a></p>
    </div>
  </footer>

</body>
</html>
`,
  );

// ---------------------------------------------------------------- features

const tools = [
  {
    id: "ai-teacher", name: "AI Teacher", art: ART_TEACHER,
    lead: "Istalgan mavzu bo‘yicha savol bering. AI sodda tilda tushuntiradi, misollar keltiradi va javoblaringizni tekshiradi.",
    steps: ["Savolingizni yozing", "Sodda tushuntirish va misol oling", "O‘z javobingizni tekshirtiring"],
    gains: ["Murakkab mavzu bir necha daqiqada tushunarli", "Matematika va fizikada qadam-baqadam yechim", "Har bir javob oxirida mashq savoli"],
  },
  {
    id: "smart-pdf", name: "Smart PDF", art: ART_PDF,
    lead: "PDF yoki Word fayl yuklang. AI uni o‘qib, konspekt, muhim joylar, terminlar va qisqa xulosa tayyorlaydi.",
    steps: ["Fayl yuklang (4 MB gacha)", "Konspekt va terminlarni oling", "Bir bosishda test yoki kartochkaga aylantiring"],
    gains: ["Uzun darslikni qisqa konspektga aylantiradi", "Inglizcha materialni ham o‘zbekcha tushuntiradi", "Fayl va konspekt arxivingizda saqlanadi"],
  },
  {
    id: "test-generator", name: "AI Test Generator", art: ART_QUIZ,
    lead: "Mavzu yoki dars matnidan avtomatik test tuzadi. Javoblaringizni tekshiradi va har bir xatoni tushuntiradi.",
    steps: ["Mavzu yoki matn kiriting", "5 yoki 10 savollik test yeching", "Natija va tushuntirishlarni ko‘ring"],
    gains: ["Imtihonga tayyorlanish uchun har kuni yangi mashq", "Xato javob nega xato ekanini bilasiz", "Natijalar Progress bo‘limida saqlanadi"],
  },
  {
    id: "flashcards", name: "Smart Flashcards", art: ART_CARDS,
    lead: "Yodlash uchun savol-javob kartochkalari yaratadi. Takrorlash vaqti sizning javoblaringizga moslashadi.",
    steps: ["Mavzu yoki matndan to‘plam yarating", "Kartochkani ko‘rib, javobni eslang", "“Bildim” yoki “Bilmadim” deb belgilang"],
    gains: ["Unutishdan oldin takrorlashni eslatadi", "Bilganlaringiz kamroq, qiyinlari tez-tez chiqadi", "Til, terminlar va sanalar uchun ideal"],
  },
  {
    id: "analytics", name: "Progress Analytics", art: ART_PROGRESS,
    lead: "Natijalaringiz, kuchli va zaif tomonlaringiz, test statistikasi va o‘qish faolligingizni bir joyda ko‘rsatadi.",
    steps: ["Vositalardan foydalaning", "Natijalar avtomatik yig‘iladi", "Nimani takrorlash kerakligini ko‘ring"],
    gains: ["Kuchli va zaif mavzular ro‘yxati", "So‘nggi 14 kunlik faollik grafigi", "Ketma-ket o‘qish kunlari hisobi"],
  },
];

const check = (t) => `<li>${t}</li>`;

const featureRows = tools
  .map(
    (t, i) => `
        <article class="feature-row" id="${t.id}">
          <div class="feature-visual">
            ${t.art.replace(/\n/g, "\n      ")}
          </div>
          <div class="feature-body">
            <span class="feature-num">0${i + 1}</span>
            <h2>${t.name}</h2>
            <p>${t.lead}</p>
            <ol class="mini-steps">
              ${t.steps.map((s) => `<li>${s}</li>`).join("\n              ")}
            </ol>
            <ul class="checks">
              ${t.gains.map(check).join("\n              ")}
            </ul>
            <a class="btn btn-primary" href="signup.html">Bepul sinab ko‘rish <span class="arrow" aria-hidden="true">→</span></a>
          </div>
        </article>`,
  )
  .join("\n");

const flowStep = (n, label, sub) => `<li><span class="flow-dot">${n}</span><strong>${label}</strong><small>${sub}</small></li>`;

const row = (name, free, pro) =>
  `<tr><td>${name}</td><td>${free}</td><td>${pro}</td></tr>`;

const faq = (q, a) => `
          <details class="faq-item">
            <summary>${q}</summary>
            <p>${a}</p>
          </details>`;

page({
  file: "features.html",
  current: "features",
  title: "Imkoniyatlar",
  description: "EDUAI imkoniyatlari: AI Teacher, Smart PDF, AI Test Generator, Smart Flashcards va Progress Analytics. Dastlabki 3 marta bepul.",
  body: `
    <!-- ============ HERO ============ -->
    <section class="page-hero">
      <div class="container">
        <h1>O‘qish uchun kerak bo‘lgan <em>hamma narsa.</em></h1>
        <p>Beshta AI vosita — bitta platformada. Dastlabki 3 marta bepul.</p>
        <a class="btn btn-primary btn-lg" href="signup.html">Bepul boshlash <span class="arrow" aria-hidden="true">→</span></a>
      </div>
    </section>

    <!-- ============ TOOL JUMP LINKS ============ -->
    <nav class="tool-jump container" aria-label="Vositalar">
      ${tools.map((t, i) => `<a href="#${t.id}"><span>0${i + 1}</span>${t.name}</a>`).join("\n      ")}
    </nav>

    <!-- ============ TOOLS ============ -->
    <section class="feature-list">
      <div class="container">
${featureRows}
      </div>
    </section>

    <!-- ============ HOW THEY CONNECT ============ -->
    <section class="flow-section">
      <div class="container">
        <div class="section-head">
          <h2>Hammasi <em>birga ishlaydi.</em></h2>
          <p>Bitta darslikdan — to‘liq o‘qish jarayoni.</p>
        </div>
        <ol class="flow">
          ${flowStep(1, "Fayl yuklang", "Smart PDF")}
          ${flowStep(2, "Konspekt oling", "muhim joylar va terminlar")}
          ${flowStep(3, "Test yeching", "AI Test Generator")}
          ${flowStep(4, "Yodlang", "Smart Flashcards")}
          ${flowStep(5, "O‘sishni ko‘ring", "Progress Analytics")}
        </ol>
        <p class="flow-note">Tushunmagan joyingizni istalgan paytda <strong>AI Teacher</strong>dan so‘rang.</p>
      </div>
    </section>

    <!-- ============ FREE vs PRO ============ -->
    <section class="compare-section">
      <div class="container">
        <div class="section-head">
          <h2>Bepul va <em>Pro.</em></h2>
          <p>Avval bepul sinab ko‘ring — yoqsa, Pro bilan har kuni foydalaning.</p>
        </div>
        <div class="compare-wrap">
          <table class="compare">
            <thead><tr><th>Imkoniyat</th><th>Bepul</th><th class="pro-col">Pro</th></tr></thead>
            <tbody>
              ${row("AI Teacher", "3 ta umumiy urinish", "Kuniga 30 tagacha")}
              ${row("Smart PDF", "3 ta umumiy urinish", "Kuniga 30 tagacha")}
              ${row("AI Test Generator", "3 ta umumiy urinish", "Kuniga 30 tagacha")}
              ${row("Smart Flashcards", "3 ta umumiy urinish", "Kuniga 30 tagacha")}
              ${row("Kartochkalarni takrorlash", "✓", "✓")}
              ${row("Progress Analytics", "✓", "✓")}
              ${row("Arxiv (savollar va fayllar)", "✓", "✓")}
            </tbody>
          </table>
        </div>
        <p class="compare-note">“3 ta umumiy urinish” — barcha AI vositalari uchun jami 3 marta. Pro’da esa barcha AI vositalari uchun jami kuniga 30 ta so‘rov. Natijalarni ko‘rish va takrorlash hisoblanmaydi.</p>
      </div>
    </section>

    <!-- ============ FAQ ============ -->
    <section class="faq-section">
      <div class="container">
        <div class="section-head">
          <h2>Ko‘p so‘raladigan <em>savollar.</em></h2>
        </div>
        <div class="faq">${faq("Bepul urinish nima?", "Ro‘yxatdan o‘tgach, AI vositalaridan jami 3 marta bepul foydalanasiz: savol berish, konspekt, test yoki kartochka yaratish. Bank kartasi kerak emas. Bepul urinishlar bitta qurilmaga bir marta beriladi.")}${faq("Qaysi fayllarni yuklash mumkin?", "PDF, Word (.docx) va oddiy matn fayllarini, 4 MB gacha. Inglizcha yoki ruscha materialdan ham o‘zbekcha konspekt olasiz.")}${faq("AI javoblari doim to‘g‘rimi?", "AI ko‘p hollarda to‘g‘ri va tushunarli javob beradi, lekin ba’zan xato qilishi mumkin. Muhim ma’lumotlarni darslik yoki o‘qituvchingiz bilan tekshiring.")}${faq("Savollarim va fayllarim saqlanadimi?", "Ha, ular sizning Arxivingizda saqlanadi va faqat sizga ko‘rinadi. Istalgan suhbat yoki faylni o‘zingiz o‘chirishingiz mumkin. Batafsil: <a href=\"privacy.html\">Maxfiylik siyosati</a>.")}${faq("Pro qanday to‘lanadi?", "Pro — bir martalik to‘lov bilan 30 kun. Kartadan avtomatik pul yechilmaydi. To‘lov Payme, Click yoki Uzum Bank orqali qabul qilinadi; tizimlar ulanguncha <button type=\"button\" class=\"link-btn\" data-contact>biz bilan bog‘laning</button>.")}
        </div>
      </div>
    </section>

    <!-- ============ CTA ============ -->
    <section class="cta-section">
      <div class="container">
        <div class="cta-band">
          <h2>Bugun bepul boshlang.</h2>
          <p>3 ta bepul urinish. Bank kartasi kerak emas.</p>
          <a class="btn btn-light btn-lg" href="signup.html">Bepul boshlash <span class="arrow" aria-hidden="true">→</span></a>
        </div>
      </div>
    </section>
`,
});

// ---------------------------------------------------------------- about

const ICON = {
  idea: '<path d="M9 18h6M10 21h4M12 3a6 6 0 0 0-3.5 10.9c.6.4 1 1.1 1 1.8V16h5v-.3c0-.7.4-1.4 1-1.8A6 6 0 0 0 12 3z"/>',
  clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3.2 2"/>',
  chart: '<path d="M4 20V14M10 20V8M16 20v-9M22 20V4M2 20h20"/>',
  chat: '<path d="M4 6a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H9l-5 4V6z"/><path d="M8.5 9h7M8.5 12.5h4.5"/>',
  shield: '<path d="M12 3l8 3v6c0 4.5-3.4 8.3-8 9-4.6-.7-8-4.5-8-9V6z"/><path d="M8.5 12l2.5 2.5 4.5-5"/>',
  heart: '<path d="M12 20s-7-4.4-7-10a4 4 0 0 1 7-2.6A4 4 0 0 1 19 10c0 5.6-7 10-7 10z"/>',
  eye: '<path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/>',
};
const icon = (k) => `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${ICON[k]}</svg>`;

const problem = (ic, title, problemText, solution) => `
          <article class="pa-card">
            <span class="pa-icon">${icon(ic)}</span>
            <h3>${title}</h3>
            <p class="pa-problem">${problemText}</p>
            <p class="pa-solution"><strong>EDUAI:</strong> ${solution}</p>
          </article>`;

const value = (ic, title, text) => `
          <div class="value-card">
            <span class="pa-icon">${icon(ic)}</span>
            <h3>${title}</h3>
            <p>${text}</p>
          </div>`;

page({
  file: "about.html",
  current: "about",
  title: "Biz haqimizda",
  description: "EDUAI — o‘zbek tilidagi aqlli o‘quv platformasi. Maqsadimiz: sifatli ta’limni har bir o‘quvchi uchun oson qilish.",
  body: `
    <!-- ============ HERO ============ -->
    <section class="page-hero">
      <div class="container">
        <h1>Har bir o‘quvchiga <em>shaxsiy ustoz.</em></h1>
        <p>EDUAI — o‘zbek tilidagi aqlli o‘quv platformasi. Biz o‘qishni sodda, tez va qiziqarli qilamiz.</p>
        <a class="btn btn-primary btn-lg" href="signup.html">Bepul boshlash <span class="arrow" aria-hidden="true">→</span></a>
      </div>
    </section>

    <!-- ============ MISSION ============ -->
    <section class="mission-section">
      <div class="container">
        <div class="mission">
          <div>
            <h2>Maqsadimiz</h2>
          </div>
          <div class="mission-text">
            <p class="mission-lead">Sifatli ta’lim faqat yaxshi repetitor topa olganlar uchun emas, <strong>hamma uchun</strong> ochiq bo‘lishi kerak.</p>
            <p>Shuning uchun biz sun’iy intellektni o‘zbek tilida, har bir o‘quvchining darajasi va tezligiga moslab ishlaydigan qildik. EDUAI tushuntiradi, misol keltiradi, tekshiradi va nimani takrorlash kerakligini eslatadi — kechayu kunduz, istalgan joyda.</p>
          </div>
        </div>
      </div>
    </section>

    <!-- ============ PROBLEMS -> SOLUTIONS ============ -->
    <section>
      <div class="container">
        <div class="section-head">
          <h2>Qaysi muammolarni <em>hal qilamiz?</em></h2>
        </div>
        <div class="pa-grid">${problem("idea", "Tushunarsiz mavzular", "Darslikdagi murakkab tushuntirish va so‘rashga odam yo‘q.", "AI Teacher istalgan mavzuni sodda tilda, misollar bilan tushuntiradi.")}${problem("clock", "Vaqt yetishmasligi", "Uzun darsliklarni o‘qib, konspekt qilishga vaqt ketadi.", "Smart PDF bir necha daqiqada konspekt, terminlar va xulosa tayyorlaydi.")}${problem("chart", "Natija ko‘rinmasligi", "Nimani bilib, nimani bilmasligingizni aniq bilmaysiz.", "Testlar, kartochkalar va Progress Analytics zaif joylaringizni ko‘rsatadi.")}
        </div>
      </div>
    </section>

    <!-- ============ VALUES ============ -->
    <section class="values-section">
      <div class="container">
        <div class="section-head">
          <h2>Qadriyatlarimiz</h2>
        </div>
        <div class="value-grid">${value("chat", "Sodda til", "Murakkab narsani oddiy so‘zlar bilan tushuntiramiz.")}${value("eye", "Halollik", "AI ba’zan xato qilishi mumkinligini ochiq aytamiz va tekshirishni o‘rgatamiz.")}${value("shield", "Maxfiylik", "Ma’lumotlaringiz faqat sizniki — arxivni istalgan paytda o‘chirasiz.")}${value("heart", "Hamma uchun", "Har kim bepul sinab ko‘ra oladi, karta talab qilinmaydi.")}
        </div>
      </div>
    </section>

    <!-- ============ CONTACT ============ -->
    <section class="cta-section">
      <div class="container">
        <div class="cta-band">
          <h2>Savol yoki taklifingiz bormi?</h2>
          <p>Biz bilan bog‘laning — fikringiz EDUAI’ni yaxshilashga yordam beradi.</p>
          <div class="cta-actions">
            <button type="button" class="btn btn-light btn-lg" data-contact aria-haspopup="dialog" aria-expanded="false">Bog‘lanish</button>
            <a class="btn btn-ghost-light btn-lg" href="signup.html">Bepul boshlash</a>
          </div>
        </div>
      </div>
    </section>
`,
});

console.log("wrote features.html, about.html");
