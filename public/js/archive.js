// Archive: past AI Teacher conversations and Smart PDF files.
(function () {
  var chats = document.getElementById("archive-chats");
  var docs = document.getElementById("archive-docs");

  function date(iso) {
    return EDU.date(iso, { short: true });
  }
  function size(bytes) {
    if (!bytes) return "";
    return bytes > 1048576 ? (bytes / 1048576).toFixed(1) + " MB" : Math.max(1, Math.round(bytes / 1024)) + " KB";
  }
  function empty(text, href, cta) {
    return '<div class="archive-empty"><p>' + text + '</p><a class="btn btn-primary btn-sm" href="' + href + '">' + cta + "</a></div>";
  }

  document.querySelectorAll('input[name="archive-tab"]').forEach(function (r) {
    r.addEventListener("change", function () {
      chats.hidden = r.value !== "chats";
      docs.hidden = r.value !== "docs";
    });
  });
  if (window.location.hash === "#fayllar") {
    document.querySelector('input[name="archive-tab"][value="docs"]').click();
  }

  function render(data) {
    chats.innerHTML = data.conversations.length
      ? data.conversations.map(function (c) {
          return '<div class="archive-item" data-kind="conversation" data-id="' + c.id + '">' +
            '<a class="archive-main" href="teacher.html?c=' + c.id + '">' +
            '<span class="archive-icon">' + EDU.icon("teacher") + "</span>" +
            "<span><strong>" + EDU.escapeHtml(c.title) + "</strong>" +
            "<small>" + c.questions + " ta savol · " + date(c.updated_at) + "</small></span></a>" +
            '<button class="archive-delete" type="button" aria-label="O‘chirish" title="O‘chirish">' + TRASH + "</button></div>";
        }).join("")
      : empty("Hali AI ustozga savol bermagansiz.", "teacher.html", "Savol berish");

    docs.innerHTML = data.documents.length
      ? data.documents.map(function (d) {
          return '<div class="archive-item" data-kind="document" data-id="' + d.id + '">' +
            '<a class="archive-main" href="pdf.html?doc=' + d.id + '">' +
            '<span class="archive-icon">' + EDU.icon("pdf") + "</span>" +
            "<span><strong>" + EDU.escapeHtml(d.title || d.filename) + "</strong>" +
            "<small>" + EDU.escapeHtml(d.filename) + (d.size_bytes ? " · " + size(d.size_bytes) : "") + " · " + date(d.created_at) + "</small></span></a>" +
            (d.has_file ? '<a class="archive-download" href="/api/archive/file?id=' + d.id + '" title="Asl faylni yuklab olish" aria-label="Yuklab olish">' + DOWNLOAD + "</a>" : "") +
            '<button class="archive-delete" type="button" aria-label="O‘chirish" title="O‘chirish">' + TRASH + "</button></div>";
        }).join("")
      : empty("Hali fayl yuklamagansiz.", "pdf.html", "Fayl yuklash");
  }

  var TRASH = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 7h16M10 11v6M14 11v6M6 7l1 12a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2l1-12M9 7V4h6v3"/></svg>';
  var DOWNLOAD = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 4v11M7 10l5 5 5-5M5 20h14"/></svg>';

  document.querySelector(".panel").addEventListener("click", function (e) {
    var btn = e.target.closest(".archive-delete");
    if (!btn) return;
    var item = btn.closest(".archive-item");
    var kind = item.getAttribute("data-kind");
    var what = kind === "conversation" ? "Bu suhbat" : "Bu fayl va uning konspekti";
    if (!confirm(what + " butunlay o‘chiriladi. Davom etasizmi?")) return;
    btn.disabled = true;
    EDU.api("/api/archive/" + kind + "?id=" + item.getAttribute("data-id"), { method: "DELETE" }).then(function (res) {
      if (res.status === 200) item.remove();
      else { btn.disabled = false; alert("O‘chirib bo‘lmadi. Qaytadan urinib ko‘ring."); }
    });
  });

  chats.innerHTML = docs.innerHTML = '<p class="muted">Yuklanmoqda…</p>';
  EDU.ready.then(function () { return EDU.api("/api/archive"); }).then(function (res) {
    if (res.status === 200) render(res.data);
    else chats.innerHTML = docs.innerHTML = '<p class="muted">Arxivni yuklab bo‘lmadi. <a href="archive.html">Qayta urinish</a></p>';
  });
})();
