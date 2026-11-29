// Smart PDF: upload a file, get study notes.
(function () {
  var form = document.getElementById("pdf-form");
  var fileInput = document.getElementById("pdf-file");
  var dropzone = document.getElementById("dropzone");
  var dzName = document.getElementById("dz-name");
  var button = form.querySelector('button[type="submit"]');
  var result = document.getElementById("notes");
  var current = null;

  var MAX = 4 * 1024 * 1024;

  function fileChosen() {
    var f = fileInput.files[0];
    dzName.textContent = f ? f.name : "Faylni tanlang yoki shu yerga tashlang";
    dropzone.classList.toggle("has-file", !!f);
  }
  fileInput.addEventListener("change", fileChosen);
  ["dragenter", "dragover"].forEach(function (ev) {
    dropzone.addEventListener(ev, function (e) { e.preventDefault(); dropzone.classList.add("drag"); });
  });
  ["dragleave", "drop"].forEach(function (ev) {
    dropzone.addEventListener(ev, function () { dropzone.classList.remove("drag"); });
  });
  dropzone.addEventListener("drop", function (e) {
    e.preventDefault();
    if (e.dataTransfer.files.length) {
      fileInput.files = e.dataTransfer.files;
      fileChosen();
    }
  });

  function notesAsText(n) {
    return [
      n.title,
      n.summary,
      "Muhim joylar:\n" + n.key_points.map(function (p, i) { return (i + 1) + ". " + p; }).join("\n"),
      n.terms.length ? "Terminlar:\n" + n.terms.map(function (t) { return "- " + t.term + ": " + t.definition; }).join("\n") : "",
      "Xulosa: " + n.conclusion
    ].filter(Boolean).join("\n\n");
  }

  // ?doc=ID reopens notes from the archive
  EDU.ready.then(function () {
    var id = Number(new URLSearchParams(window.location.search).get("doc"));
    if (!id) return;
    EDU.api("/api/archive/document?id=" + id).then(function (res) {
      if (res.status === 200 && res.data.document) render(res.data.document.notes);
    });
  });

  function render(n) {
    current = n;
    document.getElementById("notes-title").textContent = n.title;
    document.getElementById("notes-summary").innerHTML = EDU.format(n.summary);
    document.getElementById("notes-points").innerHTML = n.key_points.map(function (p) { return "<li>" + EDU.format(p) + "</li>"; }).join("");
    document.getElementById("notes-terms").innerHTML = n.terms.map(function (t) {
      return "<div><dt>" + EDU.escapeHtml(t.term) + "</dt><dd>" + EDU.format(t.definition) + "</dd></div>";
    }).join("") || "<div><dd>Terminlar topilmadi.</dd></div>";
    document.getElementById("notes-conclusion").innerHTML = EDU.format(n.conclusion);
    result.hidden = false;
    result.scrollIntoView({ behavior: "smooth", block: "start" });
  }

  form.addEventListener("submit", function (e) {
    e.preventDefault();
    EDU.showMessage(form, "");
    var f = fileInput.files[0];
    if (!f) return EDU.showMessage(form, "Iltimos, fayl tanlang.");
    if (f.size > MAX) return EDU.showMessage(form, "Fayl juda katta. 4 MB gacha bo‘lgan fayl yuklang.");

    var data = new FormData();
    data.append("file", f);
    data.append("focus", form.elements.focus.value.trim());

    EDU.busy(button, true, "O‘qilmoqda… (30 soniyagacha)");
    EDU.api("/api/pdf", { method: "POST", body: data }).then(function (res) {
      EDU.busy(button, false);
      if (res.status === 200 && res.data.notes) render(res.data.notes);
      else EDU.showMessage(form, EDU.errorText(res));
    });
  });

  document.getElementById("to-quiz").addEventListener("click", function () {
    EDU.saveMaterial(current.title, notesAsText(current));
    window.location.assign("quiz.html");
  });
  document.getElementById("to-cards").addEventListener("click", function () {
    EDU.saveMaterial(current.title, notesAsText(current));
    window.location.assign("cards.html");
  });
  document.getElementById("copy-notes").addEventListener("click", function (e) {
    var btn = e.currentTarget;
    navigator.clipboard.writeText(notesAsText(current)).then(function () {
      btn.textContent = "Nusxa olindi ✓";
      setTimeout(function () { btn.textContent = "Nusxa olish"; }, 2000);
    });
  });
})();
