// Sign-up and login forms (Better Auth endpoints under /api/auth).
(function () {
  var form = document.querySelector("form[data-auth]");
  if (!form) return;

  var mode = form.getAttribute("data-auth"); // "signup" | "login"

  // Where to go after signing in: ?next=/admin (only pages on this site), else the dashboard.
  var nextParam = new URLSearchParams(window.location.search).get("next") || "";
  var next = /^\/[a-z0-9\-\/]*$/i.test(nextParam) && nextParam.indexOf("//") === -1 ? nextParam : "/app";
  var message = form.querySelector(".form-message");
  var button = form.querySelector('button[type="submit"]');
  var label = button.firstChild.textContent;

  // Already signed in? Go straight to the app.
  fetch("/api/auth/get-session", { credentials: "same-origin" })
    .then(function (r) { return r.ok ? r.json() : null; })
    .then(function (data) { if (data && data.user) window.location.replace(next); })
    .catch(function () {});

  function show(text) {
    message.textContent = text;
    message.hidden = false;
  }

  // "Sign in with Google": shown only when Google keys are set on the server.
  var googleBlock = document.querySelector("[data-google]");
  var googleBtn = document.getElementById("google-btn");
  if (googleBlock) {
    fetch("/api/config", { credentials: "same-origin" })
      .then(function (r) { return r.ok ? r.json() : {}; })
      .then(function (cfg) { googleBlock.hidden = !cfg.google; })
      .catch(function () {});

    googleBtn.addEventListener("click", function () {
      message.hidden = true;
      googleBtn.disabled = true;
      fetch("/api/auth/sign-in/social", {
        method: "POST",
        credentials: "same-origin",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ provider: "google", callbackURL: next, errorCallbackURL: "/login?error=google" })
      })
        .then(function (r) { return r.json().catch(function () { return {}; }); })
        .then(function (data) {
          if (data && data.url) { window.location.assign(data.url); return; }
          googleBtn.disabled = false;
          show("Google orqali kirib bo‘lmadi. Qaytadan urinib ko‘ring.");
        })
        .catch(function () {
          googleBtn.disabled = false;
          show("Internet bilan bog‘lanib bo‘lmadi. Qaytadan urinib ko‘ring.");
        });
    });
  }

  if (/[?&]error=account_not_linked/.test(window.location.search)) {
    show("Bu email bilan parolli hisob allaqachon bor. Avval email va parol bilan kiring, so‘ng bosh paneldagi “Google hisobini ulash” tugmasini bosing.");
  } else if (/[?&]error=/.test(window.location.search)) {
    show("Google orqali kirish yakunlanmadi. Qaytadan urinib ko‘ring.");
  }

  function busy(on) {
    button.disabled = on;
    button.firstChild.textContent = on ? "Kuting… " : label;
  }

  var errors = {
    USER_ALREADY_EXISTS: "Bu email bilan hisob allaqachon bor. Iltimos, kiring.",
    USER_ALREADY_EXISTS_USE_ANOTHER_EMAIL: "Bu email bilan hisob allaqachon bor. Iltimos, kiring.",
    INVALID_EMAIL_OR_PASSWORD: "Email yoki parol noto‘g‘ri.",
    INVALID_EMAIL: "Iltimos, to‘g‘ri email kiriting.",
    PASSWORD_TOO_SHORT: "Parol kamida 8 ta belgidan iborat bo‘lishi kerak.",
    PASSWORD_TOO_LONG: "Parol juda uzun."
  };

  form.addEventListener("submit", function (event) {
    event.preventDefault();
    message.hidden = true;
    var f = form.elements;

    var email = f.email.value.trim().toLowerCase();
    var password = f.password.value;
    var body = { email: email, password: password };

    if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) return show(errors.INVALID_EMAIL);

    if (mode === "signup") {
      var name = f.name.value.trim();
      if (name.length < 2) return show("Iltimos, ismingizni kiriting.");
      if (password.length < 8) return show(errors.PASSWORD_TOO_SHORT);
      if (!f.consent.checked) return show("Davom etish uchun roziligingizni belgilang.");
      body.name = name;
    } else if (!password) {
      return show("Iltimos, parolni kiriting.");
    }

    busy(true);
    fetch(mode === "signup" ? "/api/auth/sign-up/email" : "/api/auth/sign-in/email", {
      method: "POST",
      credentials: "same-origin",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body)
    })
      .then(function (response) {
        if (response.ok) {
          window.location.assign(next);
          return;
        }
        return response.json().catch(function () { return {}; }).then(function (data) {
          if (response.status === 429) return show("Juda ko‘p urinish. Bir daqiqadan so‘ng qayta urinib ko‘ring.");
          if (response.status === 404) {
            // Opened from a local copy (no server) instead of the live site
            message.innerHTML = 'Kirish faqat haqiqiy saytda ishlaydi: <a href="https://eduai-g0nz.onrender.com/login">eduai-g0nz.onrender.com</a>';
            message.hidden = false;
            return;
          }
          show(errors[data && data.code] || "Xatolik yuz berdi. Iltimos, qaytadan urinib ko‘ring.");
        });
      })
      .catch(function () {
        show("Internet bilan bog‘lanib bo‘lmadi. Qaytadan urinib ko‘ring.");
      })
      .finally(function () { busy(false); });
  });
})();
