// Dashboard: the five tools as cards, plus "link your Google account".
(function () {
  var grid = document.getElementById("tool-grid");
  grid.innerHTML = EDU.tools.map(function (t) {
    var tag = t.id === "progress" ? "Bepul" : "AI · 1 urinish";
    return '<a class="tool-card" href="' + t.href + '">' +
      '<span class="tool-icon">' + EDU.icon(t.id) + "</span>" +
      "<h3>" + t.name + "</h3>" +
      "<p>" + t.desc + "</p>" +
      '<span class="tool-foot"><span class="tool-tag">' + tag + '</span><span class="tool-open">Ochish →</span></span>' +
      "</a>";
  }).join("");

  var box = document.getElementById("link-google");
  var btn = document.getElementById("link-google-btn");
  var notice = document.getElementById("link-notice");

  function showNotice(text, ok) {
    notice.textContent = text;
    notice.className = "notice " + (ok ? "ok" : "err");
    notice.hidden = false;
  }

  var params = new URLSearchParams(window.location.search);

  // Back from Payme / Click / Uzum: wait until the payment is confirmed.
  if (params.get("paid")) {
    showNotice("To‘lov tekshirilmoqda… Bu bir necha soniya olishi mumkin.", true);
    var tries = 0;
    var check = function () {
      tries += 1;
      EDU.api("/api/checkout").then(function (res) {
        var d = res.data || {};
        if (d.usage && d.usage.plan === "pro" && d.latest && d.latest.status === "paid") {
          var until = EDU.date(d.usage.pro_until, { year: false });
          showNotice("To‘lov qabul qilindi! Pro " + until + " gacha faol. Endi har kuni 30 tagacha AI so‘rovi.", true);
        } else if (d.latest && d.latest.status === "cancelled") {
          showNotice("To‘lov bekor qilindi yoki amalga oshmadi. Qaytadan urinish uchun Pro sahifasiga o‘ting.", false);
        } else if (tries < 20) {
          setTimeout(check, 3000);
        } else {
          showNotice("To‘lov hali tasdiqlanmadi. Pul yechilgan bo‘lsa, bir necha daqiqada Pro avtomatik yoqiladi. Muammo bo‘lsa, biz bilan bog‘laning.", false);
        }
      });
    };
    EDU.ready.then(check);
  }
  if (params.get("linked") === "google") showNotice("Google hisobingiz ulandi. Endi “Google orqali davom etish” bilan kirishingiz mumkin.", true);
  if (params.get("link_error")) showNotice("Google hisobini ulab bo‘lmadi. Google hisobingiz emaili saytdagi emailingiz bilan bir xil ekanini tekshiring.", false);
  if (params.has("linked") || params.has("link_error") || params.has("error") || params.has("paid")) {
    history.replaceState(null, "", window.location.pathname);
  }

  // Offer linking only when Google sign-in is on and this account isn't linked yet.
  EDU.ready.then(function () {
    return Promise.all([
      fetch("/api/config", { credentials: "same-origin" }).then(function (r) { return r.ok ? r.json() : {}; }),
      EDU.api("/api/auth/list-accounts")
    ]);
  }).then(function (results) {
    var cfg = results[0];
    var accounts = Array.isArray(results[1].data) ? results[1].data : [];
    var hasGoogle = accounts.some(function (a) { return a.providerId === "google"; });
    box.hidden = !(cfg.google && results[1].status === 200 && !hasGoogle);
  });

  btn.addEventListener("click", function () {
    EDU.busy(btn, true, "Google’ga o‘tilmoqda…");
    EDU.api("/api/auth/link-social", {
      method: "POST",
      json: { provider: "google", callbackURL: "/app?linked=google", errorCallbackURL: "/app?link_error=1" }
    }).then(function (res) {
      if (res.data && res.data.url) {
        window.location.assign(res.data.url);
        return;
      }
      EDU.busy(btn, false);
      showNotice("Google hisobini ulab bo‘lmadi. Qaytadan urinib ko‘ring.", false);
    });
  });
})();
