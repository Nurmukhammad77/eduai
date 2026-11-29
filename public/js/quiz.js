// AI Test Generator: generate, answer, check, save the score.
(function () {
  var form = document.getElementById("quiz-form");
  var button = form.querySelector('button[type="submit"]');
  var source = EDU.bindSourcePicker(form);
  var box = document.getElementById("quiz");
  var questionsEl = document.getElementById("quiz-questions");
  var scoreEl = document.getElementById("quiz-score");
  var checkBtn = document.getElementById("quiz-check");
  var newBtn = document.getElementById("quiz-new");
  var quiz = null;

  var handoff = EDU.takeMaterial();
  if (handoff) source.setMaterial(handoff.text);

  var LETTERS = ["A", "B", "C", "D"];

  function render(q) {
    quiz = q;
    document.getElementById("quiz-title").textContent = q.title;
    questionsEl.innerHTML = q.questions.map(function (item, i) {
      return '<fieldset class="question" data-index="' + i + '">' +
        "<legend><span class=\"q-num\">" + (i + 1) + "</span>" + EDU.format(item.question) + "</legend>" +
        item.options.map(function (opt, j) {
          return '<label class="option"><input type="radio" name="q' + i + '" value="' + j + '">' +
            '<span class="opt-letter">' + LETTERS[j] + "</span><span>" + EDU.format(opt) + "</span></label>";
        }).join("") +
        '<p class="explanation" hidden></p>' +
        "</fieldset>";
    }).join("");
    scoreEl.hidden = true;
    checkBtn.hidden = false;
    newBtn.hidden = true;
    box.hidden = false;
    box.scrollIntoView({ behavior: "smooth", block: "start" });
  }

  form.addEventListener("submit", function (e) {
    e.preventDefault();
    EDU.showMessage(form, "");
    var body = source.read();
    if (!body) return EDU.showMessage(form, "Iltimos, mavzu yoki matn kiriting.");

    EDU.busy(button, true, "Test tuzilmoqda… (30 soniyagacha)");
    EDU.api("/api/quiz", { method: "POST", json: body }).then(function (res) {
      EDU.busy(button, false);
      if (res.status === 200 && res.data.quiz) render(res.data.quiz);
      else EDU.showMessage(form, EDU.errorText(res));
    });
  });

  checkBtn.addEventListener("click", function () {
    var unanswered = 0;
    var score = 0;
    quiz.questions.forEach(function (item, i) {
      var fs = questionsEl.querySelector('[data-index="' + i + '"]');
      var picked = fs.querySelector("input:checked");
      if (!picked) unanswered += 1;
    });
    if (unanswered && !confirm(unanswered + " ta savolga javob bermadingiz. Baribir tekshiraymi?")) return;

    quiz.questions.forEach(function (item, i) {
      var fs = questionsEl.querySelector('[data-index="' + i + '"]');
      var picked = fs.querySelector("input:checked");
      var chosen = picked ? Number(picked.value) : -1;
      var right = chosen === item.answer_index;
      if (right) score += 1;
      fs.classList.add(right ? "is-right" : "is-wrong");
      fs.querySelectorAll(".option").forEach(function (label, j) {
        label.querySelector("input").disabled = true;
        if (j === item.answer_index) label.classList.add("correct");
        else if (j === chosen) label.classList.add("wrong");
      });
      var ex = fs.querySelector(".explanation");
      ex.innerHTML = (right ? "<strong>To‘g‘ri!</strong> " : "<strong>To‘g‘ri javob: " + LETTERS[item.answer_index] + ".</strong> ") + EDU.format(item.explanation);
      ex.hidden = false;
    });

    var total = quiz.questions.length;
    var pct = Math.round(score * 100 / total);
    scoreEl.innerHTML = "<strong>" + score + " / " + total + "</strong> · " + pct + "% — " +
      (pct >= 80 ? "Ajoyib natija!" : pct >= 60 ? "Yaxshi, lekin xatolarni qayta ko‘rib chiqing." : "Mavzuni yana bir bor takrorlang. AI ustozdan so‘rashingiz mumkin.");
    scoreEl.className = "score " + (pct >= 80 ? "good" : pct >= 60 ? "ok" : "low");
    scoreEl.hidden = false;
    checkBtn.hidden = true;
    newBtn.hidden = false;
    scoreEl.scrollIntoView({ behavior: "smooth", block: "center" });

    EDU.api("/api/quiz/result", { method: "POST", json: { topic: quiz.title, score: score, total: total } });
  });

  newBtn.addEventListener("click", function () {
    box.hidden = true;
    quiz = null;
    form.scrollIntoView({ behavior: "smooth", block: "start" });
  });
})();
