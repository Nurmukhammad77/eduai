// "Parolni unutdim" (forgot.html) and "Yangi parol" (reset.html).
(function () {
  function show(form, html, ok) {
    var el = form.querySelector(".form-message");
    el.innerHTML = html;
    el.classList.toggle("ok", !!ok);
    el.hidden = false;
  }
  function busy(btn, on, text) {
    if (!btn.dataset.label) btn.dataset.label = btn.innerHTML;
    btn.disabled = on;
    btn.innerHTML = on ? text : btn.dataset.label;
  }
  function post(url, body) {
    return fetch(url, {
      method: "POST",
      credentials: "same-origin",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body)
    }).then(function (r) {
      return r.json().catch(function () { return {}; }).then(function (data) { return { status: r.status, data: data }; });
    }, function () { return { status: 0, data: {} }; });
  }

  // ---------- forgot.html ----------
  var forgot = document.getElementById("forgot-form");
  if (forgot) {
    var enabled = true;
    fetch("/api/config", { credentials: "same-origin" })
      .then(function (r) { return r.ok ? r.json() : {}; })
      .then(function (cfg) {
        enabled = !!cfg.passwordReset;
        if (!enabled) {
          show(forgot, "Parolni email orqali tiklash hozircha ishlamaydi. Google hisobingiz bilan kiring yoki " +
            '<button type="button" class="link-btn" data-contact>biz bilan bog‘laning</button>.');
        }
      })
      .catch(function () {});

    forgot.addEventListener("submit", function (e) {
      e.preventDefault();
      var email = forgot.elements.email.value.trim().toLowerCase();
      if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) return show(forgot, "Iltimos, to‘g‘ri email kiriting.");
      if (!enabled) return;
      var btn = forgot.querySelector('button[type="submit"]');
      busy(btn, true, "Yuborilmoqda…");
      post("/api/auth/request-password-reset", { email: email, redirectTo: "/reset" }).then(function (res) {
        busy(btn, false);
        if (res.status === 200) {
          forgot.elements.email.value = "";
          show(forgot, "Agar bu email bilan hisob bo‘lsa, unga parolni tiklash havolasini yubordik. Pochtangizni (va “Spam” papkasini) tekshiring. Havola 1 soat amal qiladi.", true);
        } else if (res.status === 429) {
          show(forgot, "Juda ko‘p urinish. Bir necha daqiqadan so‘ng qayta urinib ko‘ring.");
        } else {
          show(forgot, "Xatni yuborib bo‘lmadi. Birozdan so‘ng qayta urinib ko‘ring.");
        }
      });
    });
  }

  // ---------- reset.html ----------
  var reset = document.getElementById("reset-form");
  if (reset) {
    var params = new URLSearchParams(window.location.search);
    var token = params.get("token");
    if (params.get("error") || !token) {
      show(reset, 'Havola eskirgan yoki noto‘g‘ri. <a href="forgot.html">Yangi havola so‘rang</a>.');
      reset.querySelector('button[type="submit"]').disabled = true;
    }
    reset.addEventListener("submit", function (e) {
      e.preventDefault();
      var pass = reset.elements.password.value;
      if (pass.length < 8) return show(reset, "Parol kamida 8 ta belgidan iborat bo‘lishi kerak.");
      if (pass !== reset.elements.again.value) return show(reset, "Parollar bir xil emas.");
      var btn = reset.querySelector('button[type="submit"]');
      busy(btn, true, "Saqlanmoqda…");
      post("/api/auth/reset-password", { newPassword: pass, token: token }).then(function (res) {
        busy(btn, false);
        if (res.status === 200) {
          reset.reset();
          btn.disabled = true;
          show(reset, 'Parol yangilandi. Endi <a href="login.html">yangi parol bilan kiring</a>.', true);
        } else if (res.data && res.data.code === "INVALID_TOKEN") {
          show(reset, 'Havola eskirgan yoki allaqachon ishlatilgan. <a href="forgot.html">Yangi havola so‘rang</a>.');
        } else {
          show(reset, "Parolni saqlab bo‘lmadi. Qaytadan urinib ko‘ring.");
        }
      });
    });
  }
})();
