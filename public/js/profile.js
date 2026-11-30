// Profile: account, subscription status, payment history, settings.
(function () {
  var PROVIDERS = { payme: "Payme", click: "Click", uzum: "Uzum Bank" };
  var STATUS = {
    paid: ["To‘langan", "good"],
    pending: ["Kutilmoqda", "ok"],
    cancelled: ["Bekor qilingan", "low"]
  };

  function date(iso, withYear) {
    return EDU.date(iso, { year: withYear !== false });
  }
  function money(n) {
    return String(n).replace(/\B(?=(\d{3})+(?!\d))/g, " ") + " so‘m";
  }
  function show(form, text, ok) {
    var el = form.querySelector(".form-message");
    el.textContent = text;
    el.classList.toggle("ok", !!ok);
    el.hidden = false;
  }

  function renderSubscription(p) {
    var s = p.subscription;
    var body = document.getElementById("sub-body");
    var card = document.getElementById("sub-card");
    var now = Date.now();

    if (s.plan === "pro" && s.pro_until) {
      var until = Date.parse(s.pro_until);
      var daysLeft = Math.max(0, Math.ceil((until - now) / 86400000));
      var total = (s.last_payment && s.last_payment.days) || 30;
      var pct = Math.min(100, Math.round(daysLeft * 100 / Math.max(total, daysLeft)));
      card.classList.add("is-pro");
      body.innerHTML =
        '<p class="plan-badge pro">Pro · faol</p>' +
        '<p class="sub-days"><strong>' + daysLeft + "</strong> kun qoldi</p>" +
        '<div class="sub-bar"><span style="width:' + pct + '%"></span></div>' +
        '<dl class="sub-facts">' +
        "<div><dt>Tugash sanasi</dt><dd>" + date(s.pro_until) + "</dd></div>" +
        (p.usage && p.usage.daily_limit
          ? "<div><dt>Bugun ishlatildi</dt><dd>" + p.usage.today + " / " + p.usage.daily_limit + " AI so‘rovi</dd></div>"
          : "") +
        (s.last_payment
          ? "<div><dt>Oxirgi to‘lov</dt><dd>" + date(s.last_payment.paid_at) + " · " + (PROVIDERS[s.last_payment.provider] || s.last_payment.provider) + "</dd></div>" +
            "<div><dt>Summa</dt><dd>" + money(s.last_payment.amount) + " / " + s.last_payment.days + " kun</dd></div>"
          : "") +
        "</dl>" +
        '<a class="btn btn-light btn-sm" href="pro.html">Muddatni uzaytirish</a>';
      return;
    }

    card.classList.remove("is-pro");
    var expired = s.pro_until && Date.parse(s.pro_until) <= now;
    body.innerHTML =
      '<p class="plan-badge">Bepul tarif</p>' +
      (expired ? '<p class="sub-expired">Pro muddati ' + date(s.pro_until) + " da tugagan.</p>" : "") +
      '<p class="sub-days"><strong>' + p.usage.remaining + "</strong> / " + p.usage.limit + " bepul AI urinishi qoldi</p>" +
      '<div class="sub-bar"><span style="width:' + Math.round(p.usage.remaining * 100 / p.usage.limit) + '%"></span></div>' +
      '<p class="muted">Pro bilan har kuni 30 tagacha AI so‘rovi.</p>' +
      '<a class="btn btn-primary btn-sm" href="pro.html">' + (expired ? "Pro’ni qayta yoqish" : "Pro’ga o‘tish") + "</a>";
  }

  function renderPayments(list) {
    var tbody = document.getElementById("pay-history");
    if (!list.length) {
      tbody.innerHTML = '<tr><td colspan="5" class="muted">Hali to‘lov qilinmagan.</td></tr>';
      return;
    }
    tbody.innerHTML = list.map(function (pay) {
      var st = STATUS[pay.status] || [pay.status, "ok"];
      return "<tr><td>" + date(pay.paid_at || pay.created_at) + "</td>" +
        "<td>" + (PROVIDERS[pay.provider] || pay.provider) + "</td>" +
        "<td>" + money(pay.amount) + "</td>" +
        "<td>" + pay.days + " kun</td>" +
        '<td><span class="pct ' + st[1] + '">' + st[0] + "</span></td></tr>";
    }).join("");
  }

  function renderMethods(p, googleOn) {
    var names = { password: "Email va parol", google: "Google" };
    document.getElementById("login-methods").innerHTML = p.login_methods.map(function (m) {
      return "<li><span>" + (names[m] || m) + '</span><span class="pct good">Ulangan</span></li>';
    }).join("");
    document.getElementById("password-box").hidden = p.login_methods.indexOf("password") === -1;
    document.getElementById("pf-link-google").hidden = !googleOn || p.login_methods.indexOf("google") !== -1;
    document.getElementById("pf-delete-password-field").hidden = p.login_methods.indexOf("password") === -1;
  }

  function load() {
    return Promise.all([
      EDU.api("/api/profile"),
      fetch("/api/config", { credentials: "same-origin" }).then(function (r) { return r.ok ? r.json() : {}; })
    ]).then(function (r) {
      var res = r[0];
      if (res.status !== 200) {
        document.getElementById("sub-body").innerHTML = '<p class="muted">Ma’lumotlarni yuklab bo‘lmadi. <a href="profile.html">Qayta urinish</a></p>';
        return;
      }
      var p = res.data;
      var avatar = document.getElementById("pf-avatar");
      if (p.user.image) {
        avatar.innerHTML = '<img src="' + EDU.escapeHtml(p.user.image) + '" alt="" referrerpolicy="no-referrer">';
      } else {
        avatar.textContent = (p.user.name || p.user.email || "?").charAt(0).toUpperCase();
      }
      document.getElementById("pf-name").textContent = p.user.name;
      document.getElementById("pf-email").textContent = p.user.email + (p.user.email_verified ? " ✓" : "");
      document.getElementById("verify-box").hidden = !!p.user.email_verified;
      document.getElementById("pf-since").textContent = "A’zo: " + date(p.user.created_at);
      document.getElementById("pf-name-input").value = p.user.name;
      var c = p.counts;
      document.getElementById("pf-counts").innerHTML =
        "<div><strong>" + c.conversations + "</strong><span>suhbat</span></div>" +
        "<div><strong>" + c.documents + "</strong><span>fayl</span></div>" +
        "<div><strong>" + c.tests + "</strong><span>test</span></div>" +
        "<div><strong>" + c.cards + "</strong><span>kartochka</span></div>";
      renderSubscription(p);
      renderPayments(p.payments);
      renderMethods(p, r[1].google);
    });
  }

  // Name
  document.getElementById("name-form").addEventListener("submit", function (e) {
    e.preventDefault();
    var form = e.currentTarget;
    var name = form.elements.name.value.trim();
    if (name.length < 2) return show(form, "Ism kamida 2 ta harf bo‘lsin.");
    EDU.api("/api/auth/update-user", { method: "POST", json: { name: name } }).then(function (res) {
      if (res.status === 200) {
        show(form, "Saqlandi.", true);
        document.getElementById("pf-name").textContent = name;
      } else {
        show(form, "Saqlab bo‘lmadi. Qaytadan urinib ko‘ring.");
      }
    });
  });

  // Password
  document.getElementById("password-form").addEventListener("submit", function (e) {
    e.preventDefault();
    var form = e.currentTarget;
    var next = form.elements.next.value;
    if (next.length < 8) return show(form, "Yangi parol kamida 8 ta belgi bo‘lsin.");
    EDU.api("/api/auth/change-password", {
      method: "POST",
      json: { currentPassword: form.elements.current.value, newPassword: next, revokeOtherSessions: true }
    }).then(function (res) {
      if (res.status === 200) {
        form.reset();
        show(form, "Parol o‘zgartirildi. Boshqa qurilmalardagi sessiyalar yopildi.", true);
      } else if (res.data && res.data.code === "INVALID_PASSWORD") {
        show(form, "Joriy parol noto‘g‘ri.");
      } else {
        show(form, "Parolni o‘zgartirib bo‘lmadi. Qaytadan urinib ko‘ring.");
      }
    });
  });

  // Link Google
  document.getElementById("pf-link-google").addEventListener("click", function (e) {
    var btn = e.currentTarget;
    EDU.busy(btn, true, "Google’ga o‘tilmoqda…");
    EDU.api("/api/auth/link-social", {
      method: "POST",
      json: { provider: "google", callbackURL: "/profile?linked=google", errorCallbackURL: "/profile?link_error=1" }
    }).then(function (res) {
      if (res.data && res.data.url) window.location.assign(res.data.url);
      else EDU.busy(btn, false);
    });
  });

  // Theme
  var current = window.EDUTheme ? window.EDUTheme.get() : "system";
  document.querySelectorAll('input[name="theme"]').forEach(function (r) {
    r.checked = r.value === current;
    r.addEventListener("change", function () { if (window.EDUTheme) window.EDUTheme.set(r.value); });
  });

  // Email verification: result of the emailed link (?verified=1|0) and "send again"
  (function () {
    var params = new URLSearchParams(window.location.search);
    var result = document.getElementById("verify-result");
    if (params.has("verified")) {
      var ok = params.get("verified") === "1";
      result.textContent = ok ? "Emailingiz tasdiqlandi ✓" : "Tasdiqlash havolasi eskirgan yoki ishlatilgan. Yangisini so‘rang.";
      result.classList.toggle("ok", ok);
      result.hidden = false;
      window.history.replaceState(null, "", window.location.pathname);
    }
    var btn = document.getElementById("verify-send");
    btn.addEventListener("click", function () {
      EDU.busy(btn, true, "Yuborilmoqda…");
      EDU.api("/api/auth/send-verification-email", { method: "POST", json: {} }).then(function (res) {
        EDU.busy(btn, false);
        result.classList.toggle("ok", res.status === 200);
        result.textContent = res.status === 200 ? "Xat yuborildi. Pochtangizni (va Spam papkasini) tekshiring."
          : res.status === 429 ? "Juda ko‘p urinish. Bir soatdan so‘ng qayta urinib ko‘ring."
          : "Xatni yuborib bo‘lmadi. Keyinroq urinib ko‘ring.";
        result.hidden = false;
      });
    });
  })();

  // Delete account
  document.getElementById("delete-form").addEventListener("submit", function (e) {
    e.preventDefault();
    var form = e.currentTarget;
    var email = form.elements.email.value.trim().toLowerCase();
    var needsPassword = !document.getElementById("pf-delete-password-field").hidden;
    if (!email) return show(form, "Emailingizni yozing.");
    if (needsPassword && !form.elements.password.value) return show(form, "Parolingizni kiriting.");
    if (!window.confirm("Hisobingiz va barcha ma’lumotlaringiz butunlay o‘chiriladi. Davom etasizmi?")) return;
    var btn = form.querySelector("button[type=submit]");
    EDU.busy(btn, true, "O‘chirilmoqda…");
    EDU.api("/api/account/delete", { method: "POST", json: { email: email, password: form.elements.password.value } }).then(function (res) {
      if (res.status === 200) {
        window.location.replace("index.html?hisob=ochirildi");
        return;
      }
      EDU.busy(btn, false);
      var code = res.data && res.data.code;
      if (code === "EMAIL_MISMATCH") show(form, "Email hisobingizdagi email bilan bir xil emas.");
      else if (code === "INVALID_PASSWORD") show(form, "Parol noto‘g‘ri.");
      else if (res.status === 429) show(form, "Juda ko‘p urinish. Birozdan so‘ng qayta urinib ko‘ring.");
      else show(form, "Hisobni o‘chirib bo‘lmadi. Qaytadan urinib ko‘ring.");
    });
  });

  // Logout
  document.getElementById("pf-logout").addEventListener("click", function () {
    document.getElementById("logout").click();
  });

  EDU.ready.then(load);
})();
