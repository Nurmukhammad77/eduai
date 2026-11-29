// Smart Flashcards: decks, AI-generated cards, spaced-repetition review.
(function () {
  var home = document.getElementById("cards-home");
  var deckList = document.getElementById("deck-list");
  var form = document.getElementById("cards-form");
  var details = document.getElementById("new-deck");
  var button = form.querySelector('button[type="submit"]');
  var source = EDU.bindSourcePicker(form);

  var review = document.getElementById("review");
  var front = document.getElementById("fc-front");
  var back = document.getElementById("fc-back");
  var showBtn = document.getElementById("fc-show");
  var grades = document.getElementById("fc-grades");
  var done = document.getElementById("review-done");
  var countEl = document.getElementById("review-count");
  var card = document.getElementById("flashcard");

  var queue = [];
  var deck = null;
  var reviewed = 0;

  var handoff = EDU.takeMaterial();
  if (handoff) {
    source.setMaterial(handoff.text);
    details.open = true;
  }

  function loadDecks() {
    deckList.innerHTML = '<p class="muted">Yuklanmoqda…</p>';
    EDU.api("/api/cards").then(function (res) {
      var decks = (res.data && res.data.decks) || [];
      if (!decks.length) {
        deckList.innerHTML = '<p class="muted">Hali to‘plam yo‘q. Quyida birinchisini yarating.</p>';
        details.open = true;
        return;
      }
      deckList.innerHTML = decks.map(function (d) {
        return '<div class="deck">' +
          '<div><h3>' + EDU.escapeHtml(d.title) + "</h3>" +
          "<p>" + d.total + " ta kartochka · " + d.learned + " ta o‘rganilgan</p></div>" +
          '<button class="btn ' + (d.due ? "btn-primary" : "btn-ghost") + ' btn-sm" type="button" data-deck="' + d.id + '">' +
          (d.due ? "Takrorlash (" + d.due + ")" : "Ko‘rish") + "</button></div>";
      }).join("");
    });
  }

  deckList.addEventListener("click", function (e) {
    var btn = e.target.closest("[data-deck]");
    if (btn) openDeck(Number(btn.getAttribute("data-deck")), false);
  });

  function openDeck(id, all) {
    EDU.api("/api/cards/deck?id=" + id + (all ? "&all=1" : "")).then(function (res) {
      if (res.status !== 200) return;
      deck = res.data.deck;
      queue = res.data.cards.slice();
      reviewed = 0;
      document.getElementById("review-title").textContent = deck.title;
      home.hidden = true;
      review.hidden = false;
      next();
    });
  }

  function next() {
    grades.hidden = true;
    back.hidden = true;
    card.classList.remove("flipped");
    if (!queue.length) {
      card.hidden = true;
      showBtn.hidden = true;
      done.hidden = false;
      countEl.textContent = reviewed ? reviewed + " ta takrorlandi" : "";
      return;
    }
    done.hidden = true;
    card.hidden = false;
    showBtn.hidden = false;
    var c = queue[0];
    front.textContent = c.front;
    back.textContent = c.back;
    countEl.textContent = "Qoldi: " + queue.length;
  }

  showBtn.addEventListener("click", function () {
    back.hidden = false;
    card.classList.add("flipped");
    showBtn.hidden = true;
    grades.hidden = false;
  });

  grades.addEventListener("click", function (e) {
    var btn = e.target.closest("[data-grade]");
    if (!btn || !queue.length) return;
    var grade = btn.getAttribute("data-grade");
    var c = queue.shift();
    reviewed += 1;
    if (grade === "again") queue.push(c); // see it again in this session
    EDU.api("/api/cards/review", { method: "POST", json: { card_id: c.id, grade: grade } });
    next();
  });

  document.getElementById("review-back").addEventListener("click", function () {
    review.hidden = true;
    home.hidden = false;
    loadDecks();
  });
  document.getElementById("review-all").addEventListener("click", function () {
    if (deck) openDeck(deck.id, true);
  });

  form.addEventListener("submit", function (e) {
    e.preventDefault();
    EDU.showMessage(form, "");
    var body = source.read();
    if (!body) return EDU.showMessage(form, "Iltimos, mavzu yoki matn kiriting.");

    EDU.busy(button, true, "Kartochkalar yaratilmoqda…");
    EDU.api("/api/cards", { method: "POST", json: body }).then(function (res) {
      EDU.busy(button, false);
      if (res.status === 201 && res.data.deck) {
        form.reset();
        source.setMaterial("");
        form.querySelector('input[name="source"][value="topic"]').checked = true;
        form.querySelector('input[name="source"]').dispatchEvent(new Event("change"));
        details.open = false;
        openDeck(res.data.deck.id, false);
      } else {
        EDU.showMessage(form, EDU.errorText(res));
      }
    });
  });

  EDU.ready.then(loadDecks);
})();
