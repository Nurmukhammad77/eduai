// Admin panel (/admin): read-only overview for the site owner.
// Everything shown comes from users, so it is inserted with textContent only (never innerHTML).
(function () {
  var status = document.getElementById("admin-status");
  var root = document.getElementById("admin");

  function el(tag, cls, text) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text !== undefined && text !== null) e.textContent = String(text);
    return e;
  }
  function date(v) {
    if (!v) return "—";
    var d = new Date(v);
    return isNaN(d) ? String(v) : d.toLocaleString("ru-RU", { dateStyle: "short", timeStyle: "short" });
  }
  function money(v) { return Number(v || 0).toLocaleString("ru-RU") + " so‘m"; }
  function mb(v) { return (Number(v || 0) / 1048576).toFixed(1) + " MB"; }

  function table(id, columns, rows, empty) {
    var t = document.getElementById(id);
    t.textContent = "";
    var head = el("tr");
    columns.forEach(function (c) { head.appendChild(el("th", null, c[0])); });
    var thead = el("thead");
    thead.appendChild(head);
    t.appendChild(thead);
    var body = el("tbody");
    if (!rows.length) {
      var tr = el("tr");
      var td = el("td", "admin-empty", empty);
      td.colSpan = columns.length;
      tr.appendChild(td);
      body.appendChild(tr);
    }
    rows.forEach(function (r) {
      var tr = el("tr");
      columns.forEach(function (c) { tr.appendChild(el("td", null, c[1](r))); });
      body.appendChild(tr);
    });
    t.appendChild(body);
  }

  function render(d) {
    var t = d.totals;
    var stats = document.getElementById("admin-stats");
    stats.textContent = "";
    [
      ["Tashriflar (bugun)", t.views_today, t.views_7d + " ta oxirgi 7 kunda"],
      ["Foydalanuvchilar", t.users, "+" + t.users_7d + " oxirgi 7 kunda"],
      ["Faol Pro", t.pro_active, "obunachilar"],
      ["AI so‘rovlari", t.ai_today, t.ai_7d + " ta oxirgi 7 kunda"],
      ["Tushum", money(t.revenue_uzs), t.payments_paid + " ta to‘lov"],
      ["Xabarlar", t.messages, "aloqa formasi"],
      ["Baza hajmi", mb(t.database_bytes), "fayllar: " + mb(t.file_bytes) + " (bepul chegara 1 GB)"]
    ].forEach(function (s) {
      var card = el("div", "admin-stat");
      card.appendChild(el("span", "admin-stat-label", s[0]));
      card.appendChild(el("strong", "admin-stat-value", s[1]));
      card.appendChild(el("span", "admin-stat-note", s[2]));
      stats.appendChild(card);
    });

    var days = document.getElementById("admin-days");
    days.textContent = "";
    var max = Math.max.apply(null, d.ai_by_day.map(function (x) { return x.uses; }).concat([1]));
    if (!d.ai_by_day.length) days.appendChild(el("p", "admin-empty", "Hali AI so‘rovlari yo‘q."));
    d.ai_by_day.forEach(function (x) {
      var row = el("div", "admin-bar-row");
      row.appendChild(el("span", "admin-bar-day", x.day.slice(5)));
      var bar = el("span", "admin-bar");
      bar.style.width = Math.max(2, Math.round(x.uses / max * 100)) + "%";
      row.appendChild(bar);
      row.appendChild(el("span", "admin-bar-num", x.uses));
      days.appendChild(row);
    });

    var visits = document.getElementById("admin-visits");
    visits.textContent = "";
    var vmax = Math.max.apply(null, d.views_by_day.map(function (x) { return x.views; }).concat([1]));
    if (!d.views_by_day.length) visits.appendChild(el("p", "admin-empty", "Hali tashrif yo‘q."));
    d.views_by_day.forEach(function (x) {
      var row = el("div", "admin-bar-row");
      row.appendChild(el("span", "admin-bar-day", x.day.slice(5)));
      var bar = el("span", "admin-bar");
      bar.style.width = Math.max(2, Math.round(x.views / vmax * 100)) + "%";
      row.appendChild(bar);
      row.appendChild(el("span", "admin-bar-num", x.views + (x.signups ? " / +" + x.signups : "")));
      visits.appendChild(row);
    });

    table("admin-pages", [
      ["Sahifa", function (r) { return r.path; }],
      ["Ko‘rishlar", function (r) { return r.views; }]
    ], d.top_pages, "Hali ma’lumot yo‘q.");

    table("admin-messages", [
      ["Sana", function (r) { return date(r.created_at); }],
      ["Ism", function (r) { return r.name; }],
      ["Aloqa", function (r) { return r.contact; }],
      ["Tarif", function (r) { return r.plan || "—"; }],
      ["Xabar", function (r) { return r.message || "—"; }]
    ], d.messages, "Hali xabar yo‘q.");

    table("admin-users", [
      ["Ro‘yxatdan o‘tgan", function (r) { return date(r.created_at); }],
      ["Ism", function (r) { return r.name; }],
      ["Email", function (r) { return r.email + (r.verified ? " ✓" : ""); }],
      ["Tarif", function (r) { return r.plan === "pro" ? "Pro (" + date(r.pro_until) + " gacha)" : "Bepul"; }],
      ["AI", function (r) { return r.ai_uses; }]
    ], d.users, "Hali foydalanuvchi yo‘q.");

    table("admin-payments", [
      ["Sana", function (r) { return date(r.created_at); }],
      ["Foydalanuvchi", function (r) { return r.email; }],
      ["Tizim", function (r) { return r.provider; }],
      ["Summa", function (r) { return money(r.amount); }],
      ["Holat", function (r) { return r.status; }]
    ], d.payments, "Hali to‘lov yo‘q.");

    status.hidden = true;
    root.hidden = false;
  }

  fetch("/api/admin/summary", { credentials: "same-origin" })
    .then(function (r) {
      if (r.status === 401) { window.location.replace("/login?next=/admin"); return null; }
      if (r.status === 404) { status.textContent = "Bu sahifa faqat administrator uchun."; return null; }
      if (!r.ok) throw new Error(r.status);
      return r.json();
    })
    .then(function (d) { if (d) render(d); })
    .catch(function () { status.textContent = "Ma’lumotni yuklab bo‘lmadi. Sahifani yangilang."; });
})();
