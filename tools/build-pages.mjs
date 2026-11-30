// Generates the signed-in app pages (dashboard + 5 tools) from one shell.
import { writeFileSync } from "node:fs";
import { join } from "node:path";

const out = process.argv[2];

const LOGO = `<svg viewBox="0 0 44 44" aria-hidden="true">
          <rect x="2" y="2" width="40" height="40" rx="11" fill="#2E4268"/>
          <path d="M9 16.5c3.6-1.3 7.2-1 13 1.6v14.4c-5.8-2.6-9.4-2.9-13-1.6z" fill="#fff"/>
          <path d="M35 16.5c-3.6-1.3-7.2-1-13 1.6v14.4c5.8-2.6 9.4-2.9 13-1.6z" fill="#fff" opacity=".72"/>
          <path d="M31 6.5l1.3 3.2 3.2 1.3-3.2 1.3-1.3 3.2-1.3-3.2-3.2-1.3 3.2-1.3z" fill="#F2E6D3"/>
        </svg>`;

const shell = ({ page, title, script, body }) => `<!doctype html>
<html lang="uz">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>${title} — EDUAI</title>
  <meta name="robots" content="noindex">
  <link rel="icon" href="assets/favicon.svg" type="image/svg+xml">
  <link rel="preconnect" href="https://fonts.googleapis.com">
  <link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
  <link href="https://fonts.googleapis.com/css2?family=Plus+Jakarta+Sans:wght@600;700;800&family=Inter:wght@400;500;600;700&display=swap" rel="stylesheet">
  <link rel="stylesheet" href="css/style.css">
  <script src="js/theme.js"></script>
  <script src="js/site.js" defer></script>
</head>
<body class="app-body" data-page="${page}">

  <header class="site-header">
    <div class="container nav">
      <a class="logo" href="app.html" aria-label="EDUAI — bosh panel">
        ${LOGO}
        <span>EDU<b>AI</b></span>
      </a>
      <nav class="nav-links" aria-label="Sayt menyusi">
        <a href="features.html">Imkoniyatlar</a>
        <a href="pro.html">Narxlar</a>
        <a href="about.html">Biz haqimizda</a>
        <button type="button" data-contact aria-haspopup="dialog" aria-expanded="false">Aloqa</button>
      </nav>
      <div class="app-user">
        <span class="usage-pill" id="usage-pill" hidden></span>
        <button class="btn btn-ghost btn-sm" type="button" id="logout">Chiqish</button>
      </div>
    </div>
  </header>

  <main class="app-main" id="app" hidden>
    <div class="container app-layout">
      <nav class="app-side" id="side" aria-label="Vositalar"></nav>
${body}
    </div>
  </main>

  <script src="js/common.js"></script>
${script ? `  <script src="js/${script}"></script>\n` : ""}</body>
</html>
`;

const limitBanner = `
          <div class="limit-banner" data-limit-banner hidden>
            <p><strong>Bepul urinishlar tugadi.</strong> Pro bilan har kuni 30 tagacha AI so‘rovi.</p>
            <a class="btn btn-primary btn-sm" href="pro.html">Pro’ga o‘tish</a>
          </div>`;

const sourcePicker = (id, countOptions) => `
            <div class="segmented" role="radiogroup" aria-label="Manba">
              <label><input type="radio" name="source" value="topic" checked><span>Mavzu</span></label>
              <label><input type="radio" name="source" value="material"><span>O‘z matnim</span></label>
            </div>
            <div class="field" data-source="topic">
              <label for="${id}-topic">Mavzu</label>
              <input id="${id}-topic" name="topic" type="text" maxlength="200" placeholder="Masalan: Hujayra tuzilishi">
            </div>
            <div class="field" data-source="material" hidden>
              <label for="${id}-material">Dars matni</label>
              <textarea id="${id}-material" name="material" rows="7" maxlength="30000" placeholder="Konspekt yoki darslikdan matnni shu yerga qo‘ying"></textarea>
            </div>
            <div class="field">
              <label for="${id}-count">Soni</label>
              <select id="${id}-count" name="count">${countOptions.map((n, i) => `<option value="${n}"${i === 0 ? " selected" : ""}>${n} ta</option>`).join("")}</select>
            </div>`;

const pages = [
  {
    file: "app.html",
    page: "home",
    title: "Bosh panel",
    script: "dashboard.js",
    body: `      <section class="panel dash">
        <div class="dash-hero">
          <h1>Shaxsiy <em>AI ustozingiz</em> bilan tezroq o‘rganing.</h1>
          <p>Salom<span data-user-name></span>! Quyidagi vositalardan birini tanlang.</p>
          <a class="btn btn-primary btn-lg" href="teacher.html">Savol berish <span class="arrow" aria-hidden="true">→</span></a>
        </div>
        <div class="link-google" id="link-google" hidden>
          <p><strong>Google hisobini ulang</strong> — keyingi safar bir bosishda, parolsiz kirasiz.</p>
          <button class="btn btn-ghost btn-sm" type="button" id="link-google-btn">Google hisobini ulash</button>
        </div>
        <p class="notice" id="link-notice" hidden></p>
        <div class="dash-frame">
          <div class="tool-grid" id="tool-grid"></div>
        </div>
      </section>`,
  },
  {
    file: "teacher.html",
    page: "teacher",
    title: "AI Teacher",
    script: "teacher.js",
    body: `      <section class="chat" aria-label="AI Teacher suhbati">
        <div class="chat-bar">
          <span class="chat-title" id="chat-title">Yangi suhbat</span>
          <div class="chat-actions">
            <a class="btn btn-ghost btn-sm" href="archive.html">Arxiv</a>
            <button class="btn btn-ghost btn-sm" type="button" id="new-chat">+ Yangi suhbat</button>
          </div>
        </div>
        <div class="chat-scroll" id="chat-scroll">
          <div class="chat-empty" id="chat-empty">
            <div class="success-icon" aria-hidden="true">
              <svg viewBox="0 0 24 24" fill="#fff"><path d="M12 3l2.1 5.9L20 11l-5.9 2.1L12 19l-2.1-5.9L4 11l5.9-2.1z"/></svg>
            </div>
            <h1>AI Teacher</h1>
            <p>Istalgan mavzuda savol bering — sodda tilda, misollar bilan tushuntiraman va javobingizni tekshiraman.</p>
            <div class="suggestions">
              <button type="button" class="suggestion">Fotosintez nima?</button>
              <button type="button" class="suggestion">Kasrlarni qanday qo‘shaman?</button>
              <button type="button" class="suggestion">Present Perfect qachon ishlatiladi?</button>
            </div>
          </div>
          <div class="chat-list" id="chat-list" aria-live="polite"></div>
        </div>
${limitBanner.replace(/^ {10}/gm, "        ")}
        <form class="composer" id="composer">
          <label class="visually-hidden" for="question">Savolingiz</label>
          <textarea id="question" rows="1" maxlength="4000" placeholder="Savolingizni yozing..." required></textarea>
          <button class="send-btn" type="submit" aria-label="Yuborish">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M5 12h14M13 6l6 6-6 6"/></svg>
          </button>
        </form>
      </section>`,
  },
  {
    file: "pdf.html",
    page: "pdf",
    title: "Smart PDF",
    script: "pdf.js",
    body: `      <section class="panel">
        <div class="tool-head">
          <h1>Smart PDF</h1>
          <p>PDF yoki Word fayl yuklang — konspekt, muhim joylar va terminlar tayyor bo‘ladi.</p>
        </div>

        <form class="tool-form" id="pdf-form">
          <label class="dropzone" id="dropzone">
            <input type="file" id="pdf-file" name="file" accept=".pdf,.docx,.txt,.md,application/pdf" required>
            <span class="dz-icon" aria-hidden="true">
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M12 16V4M7 9l5-5 5 5"/><path d="M4 16v3a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-3"/></svg>
            </span>
            <strong id="dz-name">Faylni tanlang yoki shu yerga tashlang</strong>
            <small>PDF, Word (.docx) yoki matn · 4 MB gacha</small>
          </label>
          <div class="field">
            <label for="pdf-focus">Nimaga e’tibor qaratay? <span class="optional">(ixtiyoriy)</span></label>
            <input id="pdf-focus" name="focus" type="text" maxlength="300" placeholder="Masalan: faqat 2-bob, formulalar">
          </div>
          <p class="form-message" role="alert" hidden></p>
          <button class="btn btn-primary" type="submit">Konspekt tayyorlash <span class="arrow" aria-hidden="true">→</span></button>
        </form>
${limitBanner}

        <article class="result notes" id="notes" hidden>
          <h2 id="notes-title"></h2>
          <p class="notes-summary" id="notes-summary"></p>
          <h3>Muhim joylar</h3>
          <ol id="notes-points"></ol>
          <h3>Terminlar</h3>
          <dl class="terms" id="notes-terms"></dl>
          <h3>Xulosa</h3>
          <p id="notes-conclusion"></p>
          <div class="result-actions">
            <button class="btn btn-primary btn-sm" type="button" id="to-quiz">Shu matndan test tuzish</button>
            <button class="btn btn-ghost btn-sm" type="button" id="to-cards">Kartochka yaratish</button>
            <button class="btn btn-ghost btn-sm" type="button" id="copy-notes">Nusxa olish</button>
          </div>
        </article>
      </section>`,
  },
  {
    file: "quiz.html",
    page: "quiz",
    title: "Test Generator",
    script: "quiz.js",
    body: `      <section class="panel">
        <div class="tool-head">
          <h1>AI Test Generator</h1>
          <p>Mavzu yoki dars matnidan test tuziladi. Javoblaringiz tekshiriladi va xatolar tushuntiriladi.</p>
        </div>

        <form class="tool-form" id="quiz-form">${sourcePicker("quiz", [5, 10])}
          <p class="form-message" role="alert" hidden></p>
          <button class="btn btn-primary" type="submit">Test tuzish <span class="arrow" aria-hidden="true">→</span></button>
        </form>
${limitBanner}

        <article class="result" id="quiz" hidden>
          <h2 id="quiz-title"></h2>
          <form id="quiz-questions"></form>
          <div class="score" id="quiz-score" hidden></div>
          <div class="result-actions">
            <button class="btn btn-primary" type="button" id="quiz-check">Tekshirish</button>
            <button class="btn btn-ghost" type="button" id="quiz-new" hidden>Yangi test</button>
          </div>
        </article>
      </section>`,
  },
  {
    file: "cards.html",
    page: "cards",
    title: "Smart Flashcards",
    script: "cards.js",
    body: `      <section class="panel">
        <div class="tool-head">
          <h1>Smart Flashcards</h1>
          <p>Yodlash kartochkalari. Qanchalik yaxshi bilsangiz, kartochka shuncha kechroq qaytadi.</p>
        </div>

        <div id="cards-home">
          <h2 class="section-label">Mening to‘plamlarim</h2>
          <div class="deck-list" id="deck-list"></div>

          <details class="new-deck" id="new-deck">
            <summary>+ Yangi to‘plam yaratish</summary>
            <form class="tool-form" id="cards-form">${sourcePicker("cards", [10, 15, 20])}
              <p class="form-message" role="alert" hidden></p>
              <button class="btn btn-primary" type="submit">Kartochkalar yaratish <span class="arrow" aria-hidden="true">→</span></button>
            </form>
          </details>
${limitBanner}
        </div>

        <div class="review" id="review" hidden>
          <div class="review-top">
            <button class="btn btn-ghost btn-sm" type="button" id="review-back">← To‘plamlar</button>
            <span class="review-count" id="review-count"></span>
          </div>
          <h2 id="review-title"></h2>
          <div class="flashcard" id="flashcard">
            <p class="fc-front" id="fc-front"></p>
            <p class="fc-back" id="fc-back" hidden></p>
          </div>
          <button class="btn btn-primary" type="button" id="fc-show">Javobni ko‘rish</button>
          <div class="grades" id="fc-grades" hidden>
            <button type="button" class="grade again" data-grade="again">Bilmadim<small>10 daqiqada</small></button>
            <button type="button" class="grade hard" data-grade="hard">Qiyin<small>tezroq</small></button>
            <button type="button" class="grade good" data-grade="good">Bildim<small>keyinroq</small></button>
            <button type="button" class="grade easy" data-grade="easy">Oson<small>ancha keyin</small></button>
          </div>
          <div class="review-done" id="review-done" hidden>
            <h3>Barakalla! 🎉</h3>
            <p>Bu to‘plamda hozircha takrorlanadigan kartochka qolmadi.</p>
            <button class="btn btn-ghost btn-sm" type="button" id="review-all">Baribir hammasini takrorlash</button>
          </div>
        </div>
      </section>`,
  },
  {
    file: "progress.html",
    page: "progress",
    title: "Progress Analytics",
    script: "progress.js",
    body: `      <section class="panel">
        <div class="tool-head">
          <h1>Progress Analytics</h1>
          <p>Natijalaringiz, kuchli va zaif tomonlaringiz, o‘qish faolligingiz.</p>
        </div>

        <div class="stats" id="stats"></div>

        <div class="progress-grid">
          <article class="card-box">
            <h2>So‘nggi 14 kun faolligi</h2>
            <div class="bars" id="bars"></div>
          </article>
          <article class="card-box">
            <h2>Mavzular</h2>
            <h3 class="topic-label good">Kuchli tomonlar</h3>
            <ul class="topic-list" id="strong"></ul>
            <h3 class="topic-label weak">E’tibor kerak</h3>
            <ul class="topic-list" id="weak"></ul>
          </article>
        </div>

        <article class="card-box">
          <h2>So‘nggi testlar</h2>
          <div class="table-wrap"><table class="results-table">
            <thead><tr><th>Mavzu</th><th>Natija</th><th>Sana</th></tr></thead>
            <tbody id="recent"></tbody>
          </table></div>
        </article>
      </section>`,
  },
  {
    file: "pro.html",
    page: "pro",
    title: "Pro obuna",
    script: "pro.js",
    body: `      <section class="panel">
        <div class="tool-head">
          <h1>EDUAI <em>Pro</em></h1>
          <p>Barcha 5 ta vositadan har kuni foydalaning.</p>
        </div>

        <p class="notice" id="pro-notice" hidden></p>

        <div class="pro-grid">
          <article class="pro-card">
            <p class="price" id="pro-price">49&nbsp;000 <span>so‘m / 30 kun</span></p>
            <ul class="checks">
              <li>Kuniga 30 tagacha AI so‘rovi</li>
              <li>PDF va Word konspektlari</li>
              <li>Testlar va kartochkalar</li>
              <li>To‘liq progress analitikasi</li>
            </ul>
            <p class="pro-status" id="pro-status"></p>
          </article>

          <article class="pay-box">
            <h2>To‘lov usulini tanlang</h2>
            <div class="pay-methods" id="pay-methods">
              <button type="button" class="pay-method" data-provider="payme" hidden>
                <strong>Payme</strong><small>Payme ilovasi yoki Uzcard / Humo karta</small>
              </button>
              <button type="button" class="pay-method" data-provider="click" hidden>
                <strong>Click</strong><small>Click ilovasi yoki Uzcard / Humo karta</small>
              </button>
              <button type="button" class="pay-method" data-provider="uzum" hidden>
                <strong>Uzum Bank</strong><small>Uzcard, Humo, Visa, Mastercard</small>
              </button>
            </div>
            <p class="muted" id="pay-none" hidden>To‘lov tizimlari tez orada ulanadi. Hozircha <a href="index.html#aloqa">biz bilan bog‘laning</a>.</p>
            <p class="form-message" id="pay-message" role="alert" hidden></p>
            <p class="pay-note">Bir martalik to‘lov, avtomatik yechib olinmaydi. 30 kun tugagach, xohlasangiz yana uzaytirasiz.</p>
          </article>
        </div>
      </section>`,
  },
  {
    file: "archive.html",
    page: "archive",
    title: "Arxiv",
    script: "archive.js",
    body: `      <section class="panel">
        <div class="tool-head">
          <h1>Arxiv</h1>
          <p>AI ustozga bergan savollaringiz va yuklagan fayllaringiz.</p>
        </div>

        <div class="segmented archive-tabs" role="tablist">
          <label><input type="radio" name="archive-tab" value="chats" checked><span>Savollar</span></label>
          <label><input type="radio" name="archive-tab" value="docs"><span>Fayllar</span></label>
        </div>

        <div class="archive-list" id="archive-chats"></div>
        <div class="archive-list" id="archive-docs" hidden></div>
      </section>`,
  },
  {
    file: "profile.html",
    page: "profile",
    title: "Profil",
    script: "profile.js",
    body: `      <section class="panel">
        <div class="tool-head">
          <h1>Profil</h1>
          <p>Hisobingiz, obunangiz va sozlamalar.</p>
        </div>

        <p class="form-message verify-note" id="verify-result" role="status" hidden></p>
        <div class="card-box verify-box" id="verify-box" hidden>
          <p><strong>Emailingiz tasdiqlanmagan.</strong> Pochtangizga kelgan “Emailni tasdiqlash” xatidagi tugmani bosing.</p>
          <button class="btn btn-ghost btn-sm" type="button" id="verify-send">Tasdiqlash xatini qayta yuborish</button>
        </div>

        <div class="profile-top">
          <article class="card-box profile-card">
            <span class="profile-avatar" id="pf-avatar" aria-hidden="true"></span>
            <div class="profile-id">
              <h2 id="pf-name">…</h2>
              <p id="pf-email"></p>
              <small id="pf-since"></small>
            </div>
            <div class="profile-counts" id="pf-counts"></div>
          </article>

          <article class="card-box sub-card" id="sub-card">
            <h2>Obuna</h2>
            <div id="sub-body"><p class="muted">Yuklanmoqda…</p></div>
          </article>
        </div>

        <article class="card-box">
          <h2>To‘lovlar tarixi</h2>
          <div class="table-wrap"><table class="results-table">
            <thead><tr><th>Sana</th><th>Usul</th><th>Summa</th><th>Muddat</th><th>Holat</th></tr></thead>
            <tbody id="pay-history"><tr><td colspan="5" class="muted">Yuklanmoqda…</td></tr></tbody>
          </table></div>
        </article>

        <div class="settings-grid">
          <article class="card-box">
            <h2>Ism</h2>
            <form class="mini-form" id="name-form">
              <div class="field">
                <label for="pf-name-input">Ismingiz</label>
                <input id="pf-name-input" name="name" type="text" maxlength="100" required>
              </div>
              <p class="form-message" role="status" hidden></p>
              <button class="btn btn-primary btn-sm" type="submit">Saqlash</button>
            </form>
          </article>

          <article class="card-box" id="password-box" hidden>
            <h2>Parol</h2>
            <form class="mini-form" id="password-form">
              <div class="field">
                <label for="pf-current">Joriy parol</label>
                <input id="pf-current" name="current" type="password" autocomplete="current-password" required>
              </div>
              <div class="field">
                <label for="pf-new">Yangi parol <span class="optional">(kamida 8 ta belgi)</span></label>
                <input id="pf-new" name="next" type="password" autocomplete="new-password" minlength="8" maxlength="128" required>
              </div>
              <p class="form-message" role="status" hidden></p>
              <button class="btn btn-primary btn-sm" type="submit">Parolni o‘zgartirish</button>
            </form>
          </article>

          <article class="card-box">
            <h2>Kirish usullari</h2>
            <ul class="login-methods" id="login-methods"></ul>
            <button class="btn btn-ghost btn-sm" type="button" id="pf-link-google" hidden>Google hisobini ulash</button>
          </article>

          <article class="card-box">
            <h2>Ko‘rinish</h2>
            <div class="segmented theme-pick" role="radiogroup" aria-label="Mavzu">
              <label><input type="radio" name="theme" value="light"><span>Yorug‘</span></label>
              <label><input type="radio" name="theme" value="dark"><span>Qorong‘i</span></label>
              <label><input type="radio" name="theme" value="system"><span>Tizim</span></label>
            </div>
            <p class="muted theme-note">“Tizim” — qurilmangiz sozlamasiga qarab avtomatik.</p>
          </article>
        </div>

        <div class="profile-footer">
          <button class="btn btn-ghost" type="button" id="pf-logout">Hisobdan chiqish</button>
        </div>

        <details class="card-box danger-box" id="delete-box">
          <summary>Hisobni o‘chirish</summary>
          <p class="muted">Hisobingiz, Arxiv (suhbatlar va fayllar), test natijalari va kartochkalar butunlay o‘chiriladi. Buni qaytarib bo‘lmaydi. Faol Pro obuna ham bekor bo‘ladi — pul qaytarilmaydi. To‘lovlar haqidagi yozuvlar qonun talabi bilan sizning ismingizsiz saqlanadi.</p>
          <form class="mini-form" id="delete-form">
            <div class="field">
              <label for="pf-delete-email">Tasdiqlash uchun emailingizni yozing</label>
              <input id="pf-delete-email" name="email" type="email" autocomplete="off" required>
            </div>
            <div class="field" id="pf-delete-password-field" hidden>
              <label for="pf-delete-password">Parolingiz</label>
              <input id="pf-delete-password" name="password" type="password" autocomplete="current-password">
            </div>
            <p class="form-message" role="status" hidden></p>
            <button class="btn btn-danger btn-sm" type="submit">Hisobni butunlay o‘chirish</button>
          </form>
        </details>
      </section>`,
  },
];

for (const p of pages) {
  writeFileSync(join(out, p.file), shell(p));
  console.log("wrote", p.file);
}
