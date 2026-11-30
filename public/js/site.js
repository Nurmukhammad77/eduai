// Site-wide bits shared by every page: the "Aloqa" (contact) popover.
// ----------------------------------------------------------------------------
// CONTACT DETAILS — edit here. Empty values are simply not shown.
var EDUAI_CONTACT = {
  phone: "+998 93 862 06 04",
  telegram: "n7matov",       // without @
  email: ""       // left empty on purpose
};
// ----------------------------------------------------------------------------
(function () {
  var c = EDUAI_CONTACT;
  var ICON = {
    phone: '<path d="M5 4h4l2 5-2.5 1.5a11 11 0 0 0 5 5L15 13l5 2v4a2 2 0 0 1-2 2A16 16 0 0 1 3 6a2 2 0 0 1 2-2z"/>',
    telegram: '<path d="M21 4L3 11l6 2.2L11 20l3.3-4.2L19 19l2-15z"/><path d="M9 13.2L18 7"/>',
    email: '<rect x="3" y="5" width="18" height="14" rx="2"/><path d="M3.5 7l8.5 6 8.5-6"/>',
    form: '<path d="M4 6a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H9l-5 4V6z"/>'
  };
  function svg(name) {
    return '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + ICON[name] + "</svg>";
  }
  function esc(s) {
    return String(s).replace(/[&<>"']/g, function (ch) {
      return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[ch];
    });
  }
  function row(icon, label, value, href) {
    return '<a class="contact-row" href="' + esc(href) + '"' + (href.indexOf("http") === 0 ? ' target="_blank" rel="noopener"' : "") + ">" +
      '<span class="ic">' + svg(icon) + "</span><span><small>" + label + "</small><strong>" + esc(value) + "</strong></span></a>";
  }

  function build() {
    var rows = [];
    if (c.phone) rows.push(row("phone", "Telefon", c.phone, "tel:" + c.phone.replace(/[^\d+]/g, "")));
    if (c.telegram) rows.push(row("telegram", "Telegram", "@" + c.telegram.replace(/^@/, ""), "https://t.me/" + c.telegram.replace(/^@/, "")));
    if (c.email) rows.push(row("email", "Email", c.email, "mailto:" + c.email));
    rows.push(row("form", "Savol yoki taklif", "Xabar yozish", "index.html#aloqa"));
    var box = document.createElement("div");
    box.className = "contact-pop";
    box.id = "contact-pop";
    box.setAttribute("role", "dialog");
    box.setAttribute("aria-label", "Aloqa");
    box.hidden = true;
    box.innerHTML = '<p class="contact-pop-title">Biz bilan bog‘lanish</p>' + rows.join("");
    document.body.appendChild(box);
    return box;
  }

  var pop = null;
  var opener = null;

  function close() {
    if (!pop || pop.hidden) return;
    pop.hidden = true;
    if (opener) opener.setAttribute("aria-expanded", "false");
  }

  function open(trigger) {
    if (!pop) pop = build();
    opener = trigger;
    pop.hidden = false;
    trigger.setAttribute("aria-expanded", "true");
    var r = trigger.getBoundingClientRect();
    var width = pop.offsetWidth;
    var left = Math.min(Math.max(12, r.left + r.width / 2 - width / 2), window.innerWidth - width - 12);
    pop.style.left = left + "px";
    pop.style.top = (r.bottom + 12) + "px";
  }

  // ☰ menu for screens where the header links don't fit (shown by CSS only there).
  var menuBtn = null;
  var menu = null;
  function buildMenu() {
    var links = document.querySelector(".site-header .nav-links");
    var host = document.querySelector(".app-user") || document.querySelector(".nav-actions") || document.querySelector(".site-header .nav");
    if (!links || !host) return;
    menuBtn = document.createElement("button");
    menuBtn.type = "button";
    menuBtn.className = "menu-toggle";
    menuBtn.setAttribute("aria-label", "Menyu");
    menuBtn.setAttribute("aria-expanded", "false");
    menuBtn.innerHTML = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" aria-hidden="true"><path d="M4 7h16M4 12h16M4 17h16"/></svg>';
    if (host.classList.contains("nav")) host.insertBefore(menuBtn, host.lastElementChild);
    else host.insertBefore(menuBtn, host.firstChild);

    menu = document.createElement("nav");
    menu.className = "mobile-menu";
    menu.setAttribute("aria-label", "Menyu");
    menu.hidden = true;
    var html = "";
    Array.prototype.forEach.call(links.children, function (el) { html += el.outerHTML; });
    if (document.body.classList.contains("app-body")) {
      html += "<hr>" +
        '<a href="archive.html">Arxiv</a>' +
        '<a href="pro.html">Pro obuna</a>' +
        '<a href="profile.html">Profil</a>' +
        '<button type="button" data-menu-logout>Chiqish</button>';
    } else if (!document.querySelector(".site-header .nav-login")) {
      // pages without a "Kirish" link in the header
    } else {
      html += '<hr><a href="login.html">Kirish</a>';
    }
    menu.innerHTML = html;
    document.body.appendChild(menu);

    menuBtn.addEventListener("click", function (e) {
      e.stopPropagation();
      if (!menu.hidden) return closeMenu();
      var r = document.querySelector(".site-header .nav").getBoundingClientRect();
      menu.style.top = (r.bottom + 8) + "px";
      menu.hidden = false;
      menuBtn.setAttribute("aria-expanded", "true");
    });
    menu.addEventListener("click", function (e) {
      if (e.target.closest("[data-menu-logout]")) {
        var lo = document.getElementById("logout");
        if (lo) lo.click();
      }
      if (e.target.closest("a, [data-menu-logout]")) closeMenu();
    });
  }
  function closeMenu() {
    if (!menu || menu.hidden) return;
    menu.hidden = true;
    menuBtn.setAttribute("aria-expanded", "false");
  }
  buildMenu();

  document.addEventListener("click", function (e) {
    if (menu && !menu.hidden && !menu.contains(e.target) && e.target !== menuBtn) {
      // a contact link inside the menu should still open the contact popover
      if (!e.target.closest("[data-contact]")) closeMenu();
    }
    var trigger = e.target.closest("[data-contact]");
    if (trigger) {
      e.preventDefault();
      if (pop && !pop.hidden && opener === trigger) close();
      else open(trigger);
      return;
    }
    if (pop && !pop.hidden && !pop.contains(e.target)) close();
  });
  document.addEventListener("keydown", function (e) { if (e.key === "Escape") close(); });
  window.addEventListener("resize", close);
  window.addEventListener("scroll", close, { passive: true });
})();

// Contact form on the home page: sends to /api/contact (Java server) in the background and
// shows the result in Uzbek on the same page.
(function () {
  var form = document.querySelector("[data-contact-form]");
  if (!form) return;
  var msg = form.querySelector(".form-message");
  function show(text, ok) {
    msg.textContent = text;
    msg.classList.toggle("ok", !!ok);
    msg.hidden = false;
  }
  if (/[?&]yuborildi=1/.test(window.location.search)) {
    show("Rahmat! Xabaringiz yuborildi. Tez orada javob beramiz.", true);
  }
  form.addEventListener("submit", function (e) {
    e.preventDefault();
    if (form.elements["bot-field"].value) return;
    var btn = form.querySelector('button[type="submit"]');
    var label = btn.innerHTML;
    btn.disabled = true;
    btn.textContent = "Yuborilmoqda…";
    fetch("/api/contact", {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded", "Accept": "application/json" },
      body: new URLSearchParams(new FormData(form)).toString()
    }).then(function (r) {
      if (!r.ok) throw new Error(r.status);
      form.reset();
      show("Rahmat! Xabaringiz yuborildi. Tez orada javob beramiz.", true);
    }).catch(function () {
      show("Xabarni yuborib bo‘lmadi. Iltimos, Telegram yoki telefon orqali bog‘laning.");
    }).then(function () {
      btn.disabled = false;
      btn.innerHTML = label;
    });
  });
})();

// Public pages (home, features, about, legal, admin): a signed-in visitor sees
// "Bosh panel" instead of "Kirish" / "Bepul boshlash".
(function () {
  var actions = document.querySelector(".site-header .nav-actions");
  var login = document.querySelector(".site-header .nav-login");
  if (!actions || !login) return;
  fetch("/api/auth/get-session", { credentials: "same-origin" })
    .then(function (r) { return r.ok ? r.json() : null; })
    .then(function (data) {
      if (!data || !data.user) return;
      login.textContent = "Profil";
      login.setAttribute("href", "/profile");
      var cta = actions.querySelector(".btn");
      if (cta) {
        cta.textContent = "Bosh panel";
        cta.setAttribute("href", "/app");
      }
      document.querySelectorAll('.mobile-menu a[href="login.html"], .mobile-menu a[href="/login.html"]').forEach(function (a) {
        a.textContent = "Bosh panel";
        a.setAttribute("href", "/app");
      });
    })
    .catch(function () {});
})();

// After an account was deleted (profile page sends the visitor here).
(function () {
  if (!/[?&]hisob=ochirildi/.test(window.location.search)) return;
  var note = document.createElement("div");
  note.className = "site-notice";
  note.setAttribute("role", "status");
  note.textContent = "Hisobingiz va ma’lumotlaringiz o‘chirildi.";
  document.body.insertBefore(note, document.body.firstChild);
  window.history.replaceState(null, "", window.location.pathname);
  setTimeout(function () { note.remove(); }, 6000);
})();
