// Light / dark theme. Loaded in <head> so the page never flashes the wrong theme.
// Preference: "light" | "dark" | "system" (default), remembered in this browser.
(function () {
  var KEY = "eduai-theme";
  var mq = window.matchMedia ? window.matchMedia("(prefers-color-scheme: dark)") : null;

  var SUN = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="4.2"/><path d="M12 2.5v2.2M12 19.3v2.2M2.5 12h2.2M19.3 12h2.2M5.3 5.3l1.6 1.6M17.1 17.1l1.6 1.6M5.3 18.7l1.6-1.6M17.1 6.9l1.6-1.6"/></svg>';
  var MOON = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M20.5 14.2A8.5 8.5 0 0 1 9.8 3.5a8.5 8.5 0 1 0 10.7 10.7z"/></svg>';

  function preference() {
    try { return localStorage.getItem(KEY) || "system"; } catch (e) { return "system"; }
  }
  function resolved(pref) {
    return pref === "dark" || (pref === "system" && mq && mq.matches) ? "dark" : "light";
  }
  function apply() {
    document.documentElement.setAttribute("data-theme", resolved(preference()));
    updateButton();
    document.dispatchEvent(new CustomEvent("eduai:theme"));
  }
  function updateButton() {
    var b = document.getElementById("theme-toggle");
    if (!b) return;
    var dark = resolved(preference()) === "dark";
    b.innerHTML = dark ? SUN : MOON;
    b.setAttribute("aria-label", dark ? "Yorug‘ rejimga o‘tish" : "Qorong‘i rejimga o‘tish");
    b.title = b.getAttribute("aria-label");
  }

  window.EDUTheme = {
    get: preference,
    resolved: function () { return resolved(preference()); },
    set: function (pref) {
      try { localStorage.setItem(KEY, pref); } catch (e) {}
      apply();
    }
  };

  apply();
  if (mq && mq.addEventListener) {
    mq.addEventListener("change", function () { if (preference() === "system") apply(); });
  }

  document.addEventListener("DOMContentLoaded", function () {
    var host = document.querySelector(".app-user") || document.querySelector(".nav-actions") || document.querySelector(".site-header .nav");
    if (!host || document.getElementById("theme-toggle")) return;
    var b = document.createElement("button");
    b.type = "button";
    b.id = "theme-toggle";
    b.className = "theme-toggle";
    b.addEventListener("click", function () {
      window.EDUTheme.set(resolved(preference()) === "dark" ? "light" : "dark");
    });
    if (host.classList.contains("nav")) host.insertBefore(b, host.lastElementChild);
    else host.insertBefore(b, host.firstChild);
    updateButton();
  });
})();
