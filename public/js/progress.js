// Progress Analytics.
(function () {
  var NAMES = { teacher: "AI Teacher", pdf: "Smart PDF", quiz: "Test", cards: "Kartochka" };

  function tile(value, label, note) {
    return '<div class="stat"><strong>' + value + "</strong><span>" + label + "</span>" + (note ? "<small>" + note + "</small>" : "") + "</div>";
  }

  function date(iso) {
    var d = new Date(iso);
    return EDU.date(d, { short: true, year: false });
  }

  var statsEl = document.getElementById("stats");
  statsEl.innerHTML = '<p class="muted">Yuklanmoqda…</p>';

  EDU.ready.then(function () {
    return EDU.api("/api/progress");
  }).then(function (res) {
    if (res.status !== 200) {
      statsEl.innerHTML = '<p class="muted">Ma’lumotlarni yuklab bo‘lmadi. <a href="progress.html">Qayta urinish</a></p>';
      return;
    }
    var p = res.data;

    var ai = p.ai_by_feature || {};
    var aiTotal = Object.keys(ai).reduce(function (s, k) { return s + ai[k]; }, 0);
    var aiNote = Object.keys(ai).map(function (k) { return (NAMES[k] || k) + ": " + ai[k]; }).join(" · ");

    document.getElementById("stats").innerHTML = [
      tile(p.quizzes.tests, "Yechilgan testlar", p.quizzes.questions + " ta savol"),
      tile(p.quizzes.tests ? p.quizzes.avg_percent + "%" : "—", "O‘rtacha natija"),
      tile(p.cards.learned + " / " + p.cards.total, "O‘rganilgan kartochkalar", p.cards.due + " ta takrorlash kutmoqda"),
      tile(p.activity.streak + " kun", "Ketma-ket o‘qish", p.activity.active_days_30 + " faol kun (30 kunda)"),
      tile(aiTotal, "AI so‘rovlari", aiNote)
    ].join("");

    var max = Math.max.apply(null, p.activity.last14.map(function (d) { return d.actions; }).concat([1]));
    document.getElementById("bars").innerHTML = p.activity.last14.map(function (d) {
      var h = Math.round(d.actions * 100 / max);
      var day = Number(d.day.slice(8, 10));
      return '<div class="bar" title="' + d.day + ": " + d.actions + ' ta faollik">' +
        '<span style="height:' + Math.max(h, d.actions ? 6 : 2) + '%"' + (d.actions ? "" : ' class="zero"') + "></span>" +
        "<small>" + day + "</small></div>";
    }).join("");

    function topicItems(list, emptyText) {
      if (!list.length) return '<li class="muted">' + emptyText + "</li>";
      return list.map(function (t) {
        return "<li><span>" + EDU.escapeHtml(t.topic) + "</span><strong>" + t.percent + "%</strong></li>";
      }).join("");
    }
    document.getElementById("strong").innerHTML = topicItems(p.topics.strong, "80% dan yuqori natijali mavzular shu yerda chiqadi.");
    document.getElementById("weak").innerHTML = topicItems(p.topics.weak, "60% dan past natijali mavzular yo‘q. Zo‘r!");

    document.getElementById("recent").innerHTML = p.quizzes.recent.length
      ? p.quizzes.recent.map(function (r) {
          var pct = Math.round(r.score * 100 / r.total);
          return "<tr><td>" + EDU.escapeHtml(r.topic) + '</td><td><span class="pct ' + (pct >= 80 ? "good" : pct >= 60 ? "ok" : "low") + '">' +
            r.score + "/" + r.total + " · " + pct + "%</span></td><td>" + date(r.created_at) + "</td></tr>";
        }).join("")
      : '<tr><td colspan="3" class="muted">Hali test yechilmagan. <a href="quiz.html">Birinchi testni boshlang →</a></td></tr>';
  });
})();
