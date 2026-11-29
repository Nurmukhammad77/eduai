// Pro page: price, payment method buttons, current plan.
(function () {
  var notice = document.getElementById("pro-notice");
  var message = document.getElementById("pay-message");
  var statusEl = document.getElementById("pro-status");

  function formatDate(iso) {
    return EDU.date(iso);
  }
  function money(n) {
    return String(n).replace(/\B(?=(\d{3})+(?!\d))/g, " ");
  }

  if (/[?&]failed=1/.test(window.location.search)) {
    notice.textContent = "To‘lov amalga oshmadi yoki bekor qilindi. Qaytadan urinib ko‘ring.";
    notice.className = "notice err";
    notice.hidden = false;
  }

  EDU.ready.then(function () {
    return EDU.api("/api/checkout");
  }).then(function (res) {
    if (res.status !== 200) return;
    var d = res.data;
    document.getElementById("pro-price").innerHTML = money(d.price) + " <span>so‘m / " + d.days + " kun</span>";

    if (d.usage && d.usage.plan === "pro" && d.usage.pro_until) {
      statusEl.textContent = "Siz Pro’dasiz: " + formatDate(d.usage.pro_until) + " gacha. To‘lov qilsangiz, muddat yana " + d.days + " kunga uzayadi.";
    }

    var any = false;
    document.querySelectorAll("[data-provider]").forEach(function (b) {
      var on = !!d.providers[b.getAttribute("data-provider")];
      b.hidden = !on;
      any = any || on;
    });
    document.getElementById("pay-none").hidden = any;
  });

  document.getElementById("pay-methods").addEventListener("click", function (e) {
    var btn = e.target.closest("[data-provider]");
    if (!btn) return;
    message.hidden = true;
    document.querySelectorAll("[data-provider]").forEach(function (b) { b.disabled = true; });
    btn.classList.add("loading");

    EDU.api("/api/checkout", { method: "POST", json: { provider: btn.getAttribute("data-provider") } }).then(function (res) {
      if (res.status === 200 && res.data.url) {
        window.location.assign(res.data.url);
        return;
      }
      document.querySelectorAll("[data-provider]").forEach(function (b) { b.disabled = false; });
      btn.classList.remove("loading");
      message.textContent = "To‘lovni boshlab bo‘lmadi. Boshqa usulni tanlang yoki birozdan so‘ng urinib ko‘ring.";
      message.hidden = false;
    });
  });
})();
