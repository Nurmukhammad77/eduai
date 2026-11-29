// AI Teacher chat. Conversations are saved to the archive; ?c=ID reopens one.
(function () {
  var list = document.getElementById("chat-list");
  var scroller = document.getElementById("chat-scroll");
  var empty = document.getElementById("chat-empty");
  var form = document.getElementById("composer");
  var input = document.getElementById("question");
  var sendBtn = form.querySelector(".send-btn");
  var titleEl = document.getElementById("chat-title");

  var history = []; // [{ role: "user" | "assistant", content }]
  var conversationId = null;
  var sending = false;

  function addBubble(role, text, extraClass) {
    empty.hidden = true;
    var el = document.createElement("div");
    el.className = "bubble " + role + (extraClass ? " " + extraClass : "");
    el.innerHTML = role === "assistant" ? EDU.format(text) : EDU.escapeHtml(text);
    list.appendChild(el);
    scroller.scrollTop = scroller.scrollHeight;
    return el;
  }

  function autosize() {
    input.style.height = "auto";
    input.style.height = Math.min(input.scrollHeight, 180) + "px";
  }

  function setConversation(id, title) {
    conversationId = id;
    titleEl.textContent = title || "Yangi suhbat";
    window.history.replaceState(null, "", id ? "teacher.html?c=" + id : "teacher.html");
  }

  function reset() {
    history = [];
    list.innerHTML = "";
    empty.hidden = false;
    setConversation(null, null);
    input.focus();
  }

  document.addEventListener("eduai:usage", function (e) {
    var out = e.detail.plan !== "pro" && e.detail.remaining === 0;
    input.disabled = out;
    sendBtn.disabled = out || sending;
  });

  function send(text) {
    text = text.trim();
    if (!text || sending || input.disabled) return;
    sending = true;
    sendBtn.disabled = true;

    history.push({ role: "user", content: text });
    addBubble("user", text);
    input.value = "";
    autosize();
    var typing = addBubble("assistant", "Yozmoqda…", "typing");

    EDU.api("/api/teacher", { method: "POST", json: { messages: history, conversation_id: conversationId } }).then(function (res) {
      typing.remove();
      if (res.status === 200 && res.data.reply) {
        history.push({ role: "assistant", content: res.data.reply });
        addBubble("assistant", res.data.reply);
        if (res.data.conversation_id && !conversationId) setConversation(res.data.conversation_id, history[0].content.slice(0, 80));
      } else {
        history.pop(); // not answered: allow asking again
        addBubble("assistant", EDU.errorText(res), "error");
      }
      sending = false;
      if (!input.disabled) {
        sendBtn.disabled = false;
        input.focus();
      }
    });
  }

  form.addEventListener("submit", function (e) {
    e.preventDefault();
    send(input.value);
  });
  input.addEventListener("keydown", function (e) {
    if (e.key === "Enter" && !e.shiftKey && !e.isComposing) {
      e.preventDefault();
      send(input.value);
    }
  });
  input.addEventListener("input", autosize);
  document.querySelectorAll(".suggestion").forEach(function (b) {
    b.addEventListener("click", function () { send(b.textContent); });
  });
  document.getElementById("new-chat").addEventListener("click", reset);

  EDU.ready.then(function () {
    var id = Number(new URLSearchParams(window.location.search).get("c"));
    if (!id) { input.focus(); return; }
    EDU.api("/api/archive/conversation?id=" + id).then(function (res) {
      if (res.status !== 200) { reset(); return; }
      res.data.messages.forEach(function (m) {
        history.push({ role: m.role, content: m.content });
        addBubble(m.role, m.content);
      });
      setConversation(res.data.conversation.id, res.data.conversation.title);
      input.focus();
    });
  });
})();
