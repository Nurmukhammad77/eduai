// Shared code for every signed-in page: session check, sidebar, usage pill, API helper.
(function () {
  var ICONS = {
    home: '<path d="M3 11l9-7 9 7v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z"/>',
    teacher: '<path d="M4 6a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H9l-5 4V6z"/><path d="M8.5 9h7M8.5 12.5h4.5"/>',
    pdf: '<path d="M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z"/><path d="M14 3v5h5M9 13h6M9 17h4"/>',
    quiz: '<path d="M10 6h10M10 12h10M10 18h10"/><path d="M3.5 6l1.5 1.5L7.5 5M3.5 12l1.5 1.5 2.5-2.5M3.5 18l1.5 1.5 2.5-2.5"/>',
    cards: '<rect x="3" y="7" width="14" height="13" rx="2"/><path d="M7 4h12a2 2 0 0 1 2 2v11"/>',
    progress: '<path d="M4 20V14M10 20V8M16 20v-9M22 20V4M2 20h20"/>',
    pro: '<path d="M12 3l2.6 5.6 6.1.7-4.5 4.2 1.2 6L12 16.6 6.6 19.5l1.2-6L3.3 9.3l6.1-.7z"/>',
    archive: '<rect x="3" y="4" width="18" height="5" rx="1.5"/><path d="M5 9v9a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V9M10 13h4"/>',
    profile: '<circle cx="12" cy="8" r="4"/><path d="M4 21a8 8 0 0 1 16 0"/>'
  };

  var TOOLS = [
    { id: "teacher", href: "teacher.html", name: "AI Teacher", desc: "Istalgan mavzuda savol bering. AI sodda tilda, misollar bilan tushuntiradi va javobingizni tekshiradi." },
    { id: "pdf", href: "pdf.html", name: "Smart PDF", desc: "PDF yoki Word yuklang. AI konspekt, muhim joylar, terminlar va qisqa xulosa tayyorlaydi." },
    { id: "quiz", href: "quiz.html", name: "AI Test Generator", desc: "Dars materialidan test tuzadi, javoblarni tekshiradi va xatolarni tushuntiradi." },
    { id: "cards", href: "cards.html", name: "Smart Flashcards", desc: "Yodlash kartochkalari. Takrorlash vaqti sizning natijangizga moslashadi." },
    { id: "progress", href: "progress.html", name: "Progress Analytics", desc: "Natijalar, kuchli va zaif tomonlar, test statistikasi va o‘qish faolligi." }
  ];

  function icon(id) {
    return '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + ICONS[id] + "</svg>";
  }

  // Uzbek dates ("26-noyabr 2026"); browsers' built-in uz-UZ format is incomplete.
  var MONTHS = ["yanvar", "fevral", "mart", "aprel", "may", "iyun", "iyul", "avgust", "sentabr", "oktabr", "noyabr", "dekabr"];
  function formatDate(iso, opts) {
    var d = new Date(iso);
    if (isNaN(d)) return "";
    opts = opts || {};
    var text = d.getDate() + "-" + (opts.short ? MONTHS[d.getMonth()].slice(0, 3) : MONTHS[d.getMonth()]);
    if (opts.year !== false) text += " " + d.getFullYear();
    return text;
  }

  function escapeHtml(text) {
    return String(text).replace(/[&<>"']/g, function (c) {
      return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c];
    });
  }

  // Escape everything, then allow **bold** only.
  function format(text) {
    return escapeHtml(text).replace(/\*\*([^*\n]+)\*\*/g, "<strong>$1</strong>");
  }

  // Sidebar
  var page = document.body.getAttribute("data-page");
  var side = document.getElementById("side");
  if (side) {
    var items = [{ id: "home", href: "app.html", name: "Bosh panel" }].concat(TOOLS, [
      { id: "archive", href: "archive.html", name: "Arxiv" },
      { id: "pro", href: "pro.html", name: "Pro obuna" },
      { id: "profile", href: "profile.html", name: "Profil" }
    ]);
    side.innerHTML = '<p class="side-title">Vositalar</p>' + items.map(function (t) {
      var active = t.id === page;
      return '<a class="side-item' + (active ? " active" : "") + '" href="' + t.href + '"' + (active ? ' aria-current="page"' : "") + ">" + icon(t.id) + "<span>" + t.name + "</span></a>";
    }).join("");
  }

  // Usage pill + limit banners
  var pill = document.getElementById("usage-pill");
  var lastUsage = null;
  function setUsage(usage) {
    if (!usage) return;
    lastUsage = usage;
    pill.hidden = false;
    pill.classList.remove("pro", "empty");
    if (usage.plan === "pro") {
      pill.textContent = usage.pro_until
        ? "Pro · " + formatDate(usage.pro_until, { short: true, year: false }) + " gacha"
        : "Pro";
      pill.classList.add("pro");
    } else {
      pill.textContent = "Bepul: " + usage.remaining + " / " + usage.limit;
      if (usage.remaining === 0) pill.classList.add("empty");
    }
    var out = usage.plan !== "pro" && usage.remaining === 0;
    document.querySelectorAll("[data-limit-banner]").forEach(function (b) { b.hidden = !out; });
    document.dispatchEvent(new CustomEvent("eduai:usage", { detail: usage }));
  }

  function toLogin() {
    // come back to this page after signing in
    window.location.replace("/login?next=" + encodeURIComponent(window.location.pathname.replace(/\.html$/, "")));
  }

  // fetch wrapper: always resolves to { status, data }; sends the user to login on 401.
  // Read-only (GET) requests are retried once on a server or network error.
  function api(url, options) {
    options = options || {};
    var isGet = !options.method || options.method === "GET";
    return send(url, options).then(function (res) {
      if (isGet && (res.status === 0 || res.status >= 500)) {
        return new Promise(function (r) { setTimeout(r, 800); }).then(function () { return send(url, options); });
      }
      return res;
    });
  }

  function send(url, options) {
    var opts = { credentials: "same-origin", method: options.method || "GET", headers: {} };
    if (options.json !== undefined) {
      opts.headers["Content-Type"] = "application/json";
      opts.body = JSON.stringify(options.json);
    } else if (options.body) {
      opts.body = options.body;
    }
    return fetch(url, opts).then(function (r) {
      return r.json().catch(function () { return {}; }).then(function (data) {
        if (r.status === 401) { toLogin(); }
        if (data && data.usage) setUsage(data.usage);
        return { status: r.status, data: data || {} };
      });
    }, function () {
      return { status: 0, data: { error: "network" } };
    });
  }

  var MESSAGES = {
    limit_reached: "Bepul urinishlar tugadi. Davom etish uchun Pro’ga o‘ting.",
    daily_limit: "Bugungi limit tugadi (kuniga 30 ta AI so‘rovi). Ertaga yana davom etasiz — natijalar, arxiv va kartochkalarni takrorlash ishlayveradi.",
    device_limit: "Bu qurilmada bepul urinishlar allaqachon ishlatilgan. Davom etish uchun Pro’ga o‘ting.",
    network_limit: "Bugun shu tarmoqdan juda ko‘p bepul so‘rov yuborildi. Google hisobingiz bilan kiring yoki Pro’ga o‘ting.",
    free_busy: "Bugungi bepul urinishlar soni tugadi. Ertaga qayta urinib ko‘ring yoki Pro’ga o‘ting — Pro foydalanuvchilar uchun ishlayveradi.",
    busy: "Hozir juda band. Bir ozdan so‘ng qayta urinib ko‘ring.",
    refused: "Kechirasiz, bu so‘rovga javob bera olmayman. Boshqa mavzuni sinab ko‘ring.",
    too_long: "Matn juda uzun. Iltimos, qisqaroq qismini kiriting (30 000 belgigacha).",
    text_too_long: "Fayldagi matn juda uzun. Iltimos, kichikroq qismini yuklang.",
    missing_source: "Iltimos, mavzu yoki matn kiriting.",
    file_too_large: "Fayl juda katta. 4 MB gacha bo‘lgan fayl yuklang.",
    unsupported_type: "Bu turdagi fayl qo‘llab-quvvatlanmaydi. PDF, Word (.docx) yoki matn fayl yuklang.",
    unreadable_file: "Faylni o‘qib bo‘lmadi. Boshqa faylni sinab ko‘ring.",
    empty_file: "Faylda matn topilmadi.",
    network: "Internet bilan bog‘lanib bo‘lmadi. Qaytadan urinib ko‘ring.",
    ai_not_configured: "AI xizmati hozircha sozlanmagan."
  };
  function errorText(res) {
    var code = res && res.data && res.data.error;
    return MESSAGES[code] || "Xatolik yuz berdi. Qaytadan urinib ko‘ring — urinish hisobdan olinmaydi.";
  }

  // Hands study material from one tool to another (e.g. PDF notes -> test).
  function saveMaterial(title, text) {
    try { sessionStorage.setItem("eduai_material", JSON.stringify({ title: title, text: text })); } catch (e) {}
  }
  function takeMaterial() {
    try {
      var raw = sessionStorage.getItem("eduai_material");
      sessionStorage.removeItem("eduai_material");
      return raw ? JSON.parse(raw) : null;
    } catch (e) { return null; }
  }

  // Switches between the "topic" and "material" inputs of a tool form.
  function bindSourcePicker(form) {
    function sync() {
      var value = form.querySelector('input[name="source"]:checked').value;
      form.querySelectorAll("[data-source]").forEach(function (el) {
        el.hidden = el.getAttribute("data-source") !== value;
      });
    }
    form.querySelectorAll('input[name="source"]').forEach(function (r) { r.addEventListener("change", sync); });
    sync();
    return {
      setMaterial: function (text) {
        form.querySelector('input[name="source"][value="material"]').checked = true;
        form.elements.material.value = text;
        sync();
      },
      read: function () {
        var useMaterial = form.querySelector('input[name="source"]:checked').value === "material";
        var body = { count: Number(form.elements.count.value) };
        if (useMaterial) body.material = form.elements.material.value.trim();
        else body.topic = form.elements.topic.value.trim();
        return (body.material || body.topic) ? body : null;
      }
    };
  }

  // Shows a message inside a form's .form-message element.
  function showMessage(form, text) {
    var el = form.querySelector(".form-message");
    if (!el) return;
    el.textContent = text || "";
    el.hidden = !text;
  }

  // Button "busy" state with a label swap.
  function busy(button, on, text) {
    if (!button.dataset.label) button.dataset.label = button.innerHTML;
    button.disabled = on;
    button.innerHTML = on ? (text || "Tayyorlanmoqda…") : button.dataset.label;
  }

  document.getElementById("logout").addEventListener("click", function () {
    fetch("/api/auth/sign-out", {
      method: "POST",
      credentials: "same-origin",
      headers: { "Content-Type": "application/json" },
      body: "{}"
    }).finally(function () { window.location.replace("index.html"); });
  });

  var ready = fetch("/api/auth/get-session", { credentials: "same-origin" })
    .then(function (r) { return r.ok ? r.json() : null; })
    .then(function (data) {
      if (!data || !data.user) { toLogin(); return new Promise(function () {}); }
      var first = (data.user.name || "").split(" ")[0];
      document.querySelectorAll("[data-user-name]").forEach(function (el) { el.textContent = first ? ", " + first : ""; });
      document.getElementById("app").hidden = false;

      // Header avatar -> profile page
      var userBox = document.querySelector(".app-user");
      if (userBox && !document.getElementById("avatar-link")) {
        var a = document.createElement("a");
        a.id = "avatar-link";
        a.className = "avatar-link";
        a.href = "profile.html";
        a.title = "Profil";
        a.setAttribute("aria-label", "Profil");
        if (data.user.image) {
          var img = document.createElement("img");
          img.src = data.user.image;
          img.alt = "";
          img.referrerPolicy = "no-referrer";
          a.appendChild(img);
        } else {
          a.textContent = (first || data.user.email || "?").charAt(0).toUpperCase();
        }
        userBox.insertBefore(a, document.getElementById("logout"));
      }
      api("/api/teacher").then(function (res) {
        if (res.status === 200 && res.data.plan) setUsage(res.data);
      });
      return data.user;
    }, function () { toLogin(); return new Promise(function () {}); });

  window.EDU = {
    ready: ready,
    api: api,
    tools: TOOLS,
    icon: icon,
    format: format,
    date: formatDate,
    escapeHtml: escapeHtml,
    errorText: errorText,
    setUsage: setUsage,
    usage: function () { return lastUsage; },
    saveMaterial: saveMaterial,
    takeMaterial: takeMaterial,
    bindSourcePicker: bindSourcePicker,
    showMessage: showMessage,
    busy: busy
  };
})();
