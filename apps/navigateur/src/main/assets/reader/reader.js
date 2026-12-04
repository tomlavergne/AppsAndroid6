// Mode lecture : sur demande de l'app, extrait l'article de la page (Readability) et le renvoie.
"use strict";
const port = browser.runtime.connectNative("reader");
port.onMessage.addListener((msg) => {
  if (!msg || msg.action !== "extract") return;
  try {
    const article = new Readability(document.cloneNode(true)).parse();
    if (article && article.content) {
      port.postMessage({
        ok: true,
        title: article.title || document.title || "",
        byline: article.byline || "",
        site: article.siteName || location.hostname,
        content: article.content,
      });
    } else {
      port.postMessage({ ok: false });
    }
  } catch (e) {
    port.postMessage({ ok: false });
  }
});
