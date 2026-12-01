/*
 * Lecture : mise en page d'un chapitre dans le WebView.
 *
 * L'app place window.LEC (configuration) avant ce script et expose window.Native (reader/Bridge.kt).
 * Repère des positions : le décalage d'un caractère dans le texte du <body> (nœuds texte hors
 * script/style), le même que Markup.bodyText côté Kotlin. Il ne dépend ni de la police ni de la
 * taille, donc une position survit aux changements de réglages.
 *
 * Mode pages : le <body> est découpé en colonnes de la largeur de l'écran, et une page = une
 * colonne, atteinte par window.scrollTo. Mode défilement : simple défilement vertical du chapitre.
 */
(function () {
  'use strict';
  var N = window.Native;
  var C = window.LEC;
  var W = 0, H = 0;
  var page = 0, pages = 1;
  var nodes = [], starts = [], total = 0;
  var cur = 0;            // début de la page affichée
  var ready = false;
  var styleEl = null;
  var TOP = 14, BOTTOM = 6;

  function paged() { return C.style.paged; }

  // ------------------------------------------------------------------ styles

  function css() {
    var s = C.style, m = s.margin, r = [];
    var html = 'margin:0!important;padding:0!important;background:' + s.bg + '!important;';
    if (paged()) html += 'overflow:hidden!important;height:' + H + 'px!important;';
    r.push('html{' + html + '}');
    var b = 'margin:0!important;color:' + s.fg + '!important;background:transparent!important;' +
      'max-width:none!important;min-width:0!important;width:auto!important;box-sizing:border-box!important;';
    if (paged()) {
      var cw = Math.max(40, W - 2 * m);
      b += 'height:' + H + 'px!important;padding:' + TOP + 'px ' + m + 'px ' + BOTTOM + 'px ' + m + 'px!important;' +
        '-webkit-column-width:' + cw + 'px!important;column-width:' + cw + 'px!important;' +
        '-webkit-column-gap:' + (2 * m) + 'px!important;column-gap:' + (2 * m) + 'px!important;' +
        '-webkit-column-fill:auto!important;column-fill:auto!important;overflow:visible!important;';
    } else {
      b += 'height:auto!important;padding:' + TOP + 'px ' + m + 'px ' + Math.round(H / 3) + 'px ' + m + 'px!important;';
    }
    r.push('body{' + b + '}');
    r.push('body *{color:inherit!important;background-color:transparent!important}');
    r.push('a,a *{color:' + s.link + '!important;text-decoration:none!important}');
    r.push('img{height:auto!important}');
    r.push('img,svg,video{max-width:100%!important;max-height:' + (H - TOP - BOTTOM - 4) + 'px!important;' +
      'object-fit:contain;-webkit-column-break-inside:avoid;break-inside:avoid}');
    r.push('pre{white-space:pre-wrap!important;word-wrap:break-word}');
    r.push('table{max-width:100%!important}');
    r.push('p,li,blockquote,dd{orphans:2;widows:2}');
    if (s.lineHeight) {
      r.push('body,body p,body div,body li,body blockquote,body dd,body span{line-height:' + s.lineHeight + '!important}');
    }
    if (s.font) {
      r.push('body,body *:not(pre):not(code):not(kbd):not(samp):not(tt){font-family:' + s.font + '!important}');
    }
    if (s.justify) {
      r.push('body p,body li,body dd,body blockquote{text-align:justify;-webkit-hyphens:auto;hyphens:auto}');
    }
    for (var i = 0; i < s.hl.length; i++) {
      r.push('body .lec-hl.lec-c' + i + '{background-color:' + s.hl[i] + '!important;border-radius:2px}');
    }
    r.push('body .lec-note{border-bottom:2px dotted ' + s.link + '!important}');
    r.push('body .lec-hit{background-color:' + s.hit + '!important;border-radius:2px}');
    r.push('*{-webkit-tap-highlight-color:rgba(0,0,0,0)}');
    return r.join('\n');
  }

  function applyStyle() {
    W = window.innerWidth;
    H = window.innerHeight;
    if (!styleEl) {
      styleEl = document.createElement('style');
      styleEl.id = 'lec-style';
    }
    // Toujours en dernier : après les feuilles de style du livre
    (document.head || document.documentElement).appendChild(styleEl);
    styleEl.textContent = css();
  }

  // ------------------------------------------------------------------ texte et positions

  function skipped(n) {
    for (var p = n.parentNode; p && p !== document.body; p = p.parentNode) {
      var t = p.nodeName.toUpperCase();
      if (t === 'SCRIPT' || t === 'STYLE' || t === 'NOSCRIPT') return true;
    }
    return false;
  }

  function index() {
    nodes = []; starts = []; total = 0;
    if (!document.body) return;
    var w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
    var n;
    while ((n = w.nextNode())) {
      if (skipped(n)) continue;
      n.__lec = nodes.length;
      nodes.push(n);
      starts.push(total);
      total += n.data.length;
    }
  }

  /** [nœud, décalage dans le nœud] du caractère o. */
  function locate(o) {
    if (!nodes.length) return null;
    o = Math.max(0, Math.min(o, total - 1));
    var lo = 0, hi = nodes.length - 1;
    while (lo < hi) {
      var mid = (lo + hi + 1) >> 1;
      if (starts[mid] <= o) lo = mid; else hi = mid - 1;
    }
    return [nodes[lo], o - starts[lo]];
  }

  function rectAt(o) {
    var p = locate(o);
    if (!p) return null;
    var len = p[0].data.length;
    if (!len) return null;
    var off = Math.min(p[1], len - 1);
    var r = document.createRange();
    r.setStart(p[0], off);
    r.setEnd(p[0], off + 1);
    var rects = r.getClientRects();
    for (var i = 0; i < rects.length; i++) {
      if (rects[i].width > 0 || rects[i].height > 0) return rects[i];
    }
    return null;
  }

  /** Rectangle du caractère o, ou du plus proche affiché (les blancs fusionnés n'en ont pas). */
  function rectNear(o) {
    var d, r;
    for (d = 0; d < 300 && o + d < total; d++) { r = rectAt(o + d); if (r) return r; }
    for (d = 1; d < 300 && o - d >= 0; d++) { r = rectAt(o - d); if (r) return r; }
    return null;
  }

  /** Premier décalage dont le caractère vérifie pred(rect), par dichotomie ; total si aucun. */
  function firstWhere(pred) {
    var lo = 0, hi = total;
    while (lo < hi) {
      var mid = (lo + hi) >> 1;
      var r = rectNear(mid);
      if (r && pred(r)) hi = mid; else lo = mid + 1;
    }
    return lo;
  }

  function visibleStart() {
    return paged() ? firstWhere(function (r) { return r.left >= -1; })
      : firstWhere(function (r) { return r.bottom > 1; });
  }

  function visibleEnd() {
    return paged() ? firstWhere(function (r) { return r.left >= W - 1; })
      : firstWhere(function (r) { return r.top >= H - 1; });
  }

  /** Position d'un point de la frontière d'une sélection (nœud quelconque) en décalage. */
  function boundary(container, off) {
    if (container.nodeType === 3 && nodes[container.__lec] === container) {
      return starts[container.__lec] + Math.min(off, container.data.length);
    }
    var r = document.createRange();
    r.setStart(container, off);
    r.collapse(true);
    var lo = 0, hi = nodes.length;
    while (lo < hi) {
      var mid = (lo + hi) >> 1;
      if (r.comparePoint(nodes[mid], 0) >= 0) hi = mid; else lo = mid + 1;
    }
    return lo < nodes.length ? starts[lo] : total;
  }

  // ------------------------------------------------------------------ pages

  function measure() {
    if (paged()) {
      var sw = Math.max(document.documentElement.scrollWidth, document.body ? document.body.scrollWidth : 0);
      pages = Math.max(1, Math.ceil((sw - 2) / W));
    } else {
      pages = Math.max(1, Math.ceil(scrollMax() / H) + 1);
    }
  }

  function scrollMax() {
    var h = Math.max(document.documentElement.scrollHeight, document.body ? document.body.scrollHeight : 0);
    return Math.max(0, h - H);
  }

  function setPage(p) {
    page = Math.max(0, Math.min(pages - 1, p));
    window.scrollTo(page * W, 0);
  }

  function pageOfRect(r) {
    return Math.floor((r.left + window.scrollX + 1) / W);
  }

  function yOfRect(r) {
    return Math.max(0, r.top + window.scrollY - TOP);
  }

  function elementFor(id) {
    if (!id) return null;
    return document.getElementById(id) || document.getElementsByName(id)[0] || null;
  }

  function goTarget(t) {
    t = t || { t: 'start' };
    var r = null, el;
    if (t.t === 'off' || t.t === 'hit') r = rectNear(t.o);
    // Ancre : position du premier caractère qui la suit (voir nearLink pour la raison).
    if (t.t === 'anchor' && (el = elementFor(t.id))) r = rectNear(boundary(el, 0));
    if (paged()) {
      var p = 0;
      if (t.t === 'end') p = pages - 1;
      else if (t.t === 'frac') p = Math.round(t.f * (pages - 1));
      else if (r) p = pageOfRect(r);
      setPage(p);
    } else {
      var y = 0;
      if (t.t === 'end') y = scrollMax();
      else if (t.t === 'frac') y = t.f * scrollMax();
      else if (r) y = yOfRect(r) - (t.t === 'hit' ? H / 3 : 0);
      window.scrollTo(0, y);
    }
  }

  function report() {
    if (!ready) return;
    var start = visibleStart(), end = visibleEnd();
    cur = start;
    var pg, frac;
    if (paged()) {
      pg = page;
      frac = pages > 1 ? page / (pages - 1) : 1;
    } else {
      var max = scrollMax();
      pg = Math.min(pages - 1, Math.round(window.scrollY / H));
      frac = max > 0 ? window.scrollY / max : 1;
    }
    N.page(JSON.stringify({ gen: C.gen, page: pg, pages: pages, start: start, end: Math.max(start, end), frac: frac }));
  }

  /** Remet la page en place après un changement de réglages ou de taille, sur le même texte. */
  function relayout(keep) {
    applyStyle();
    measure();
    goTarget({ t: 'off', o: keep });
    report();
  }

  // ------------------------------------------------------------------ surlignages

  function wrap(start, end, make) {
    if (end <= start) return;
    var parts = [];
    for (var i = 0; i < nodes.length; i++) {
      var s0 = starts[i], len = nodes[i].data.length;
      if (s0 + len <= start) continue;
      if (s0 >= end) break;
      var a = Math.max(start - s0, 0), b = Math.min(end - s0, len);
      if (b > a && /\S/.test(nodes[i].data.substring(a, b))) parts.push([nodes[i], a, b]);
    }
    for (var k = 0; k < parts.length; k++) {
      var n = parts[k][0], x = parts[k][1], y = parts[k][2];
      if (x > 0) { n = n.splitText(x); y -= x; }
      if (y < n.data.length) n.splitText(y);
      var span = make();
      n.parentNode.insertBefore(span, n);
      span.appendChild(n);
    }
    index();
  }

  function unwrap(id) {
    var list = document.querySelectorAll('[data-lec="' + id + '"]');
    for (var i = 0; i < list.length; i++) {
      var sp = list[i], p = sp.parentNode;
      while (sp.firstChild) p.insertBefore(sp.firstChild, sp);
      p.removeChild(sp);
      p.normalize();
    }
    index();
  }

  function addHighlight(h) {
    wrap(h.start, h.end, function () {
      var s = document.createElement('span');
      s.className = 'lec-hl lec-c' + h.color + (h.note ? ' lec-note' : '');
      s.setAttribute('data-lec', String(h.id));
      return s;
    });
  }

  function setHit(start, end) {
    unwrap('hit');
    if (end > start) {
      wrap(start, end, function () {
        var s = document.createElement('span');
        s.className = 'lec-hit';
        s.setAttribute('data-lec', 'hit');
        return s;
      });
    }
  }

  function hasSelection() {
    var s = window.getSelection();
    return s && s.rangeCount > 0 && !s.isCollapsed;
  }

  // ------------------------------------------------------------------ gestes

  function closest(el, test) {
    for (; el && el !== document; el = el.parentNode) if (el.nodeType === 1 && test(el)) return el;
    return null;
  }

  /** Lien le plus proche du doigt (24 px) : les appels de note en exposant sont minuscules. */
  function nearLink(x, y) {
    var best = null, bestD = 24 * 24;
    var links = document.querySelectorAll('a[href]');
    var range = document.createRange();
    for (var i = 0; i < links.length; i++) {
      // Rectangles du texte du lien : ceux des éléments sont faux en colonnes dans les vieux WebView.
      range.selectNodeContents(links[i]);
      var rs = range.getClientRects();
      for (var k = 0; k < rs.length; k++) {
        var r = rs[k];
        if (r.right < 0 || r.left > W) continue;
        var dx = x < r.left ? r.left - x : x > r.right ? x - r.right : 0;
        var dy = y < r.top ? r.top - y : y > r.bottom ? y - r.bottom : 0;
        var d = dx * dx + dy * dy;
        if (d < bestD) { bestD = d; best = links[i]; }
      }
    }
    return best;
  }

  document.addEventListener('click', function (e) {
    if (hasSelection()) return;
    var a = closest(e.target, function (x) { return x.nodeName.toUpperCase() === 'A' && x.getAttribute('href'); }) ||
      nearLink(e.clientX, e.clientY);
    if (a) {
      e.preventDefault();
      var href = a.href;
      if (href.indexOf(C.origin) === 0) N.link(href);
      else if (/^(https?|mailto):/i.test(href)) N.external(href);
      return;
    }
    var hl = closest(e.target, function (x) { return x.classList && x.classList.contains('lec-hl'); });
    if (hl) { N.highlight(hl.getAttribute('data-lec')); return; }
    var x = e.clientX / W;
    N.tap(x < 0.3 ? -1 : x > 0.7 ? 1 : 0);
  }, true);

  var tx = 0, ty = 0, tt = 0;
  document.addEventListener('touchstart', function (e) {
    var t = e.touches[0];
    tx = t.clientX; ty = t.clientY; tt = Date.now();
  }, { passive: true });
  // En mode pages, le doigt ne fait jamais défiler le document : c'est l'app qui tourne la page.
  // (Les vieux WebView font défiler malgré overflow:hidden.)
  document.addEventListener('touchmove', function (e) {
    if (paged() && !hasSelection()) e.preventDefault();
  }, { passive: false });
  document.addEventListener('touchend', function (e) {
    if (!paged() || hasSelection() || e.touches.length) return;
    var t = e.changedTouches[0], dx = t.clientX - tx, dy = t.clientY - ty;
    if (Math.abs(dx) > 40 && Math.abs(dx) > Math.abs(dy) * 1.5 && Date.now() - tt < 800) N.swipe(dx < 0 ? 1 : -1);
    setTimeout(snap, 250);
  }, { passive: true });

  /** Remet la page courante exactement en place (après un geste ou une sélection). */
  function snap() {
    if (ready && paged() && !hasSelection() && Math.abs(window.scrollX - page * W) > 1) window.scrollTo(page * W, 0);
  }

  var scrollTimer = 0;
  window.addEventListener('scroll', function () {
    if (!ready) return;
    if (paged()) { snap(); return; } // la sélection de texte peut faire glisser la page
    clearTimeout(scrollTimer);
    scrollTimer = setTimeout(report, 150);
  });
  document.addEventListener('selectionchange', snap);

  var resizeTimer = 0;
  window.addEventListener('resize', function () {
    if (!ready || (window.innerWidth === W && window.innerHeight === H)) return;
    var keep = cur;
    clearTimeout(resizeTimer);
    resizeTimer = setTimeout(function () { relayout(keep); }, 150);
  });

  // ------------------------------------------------------------------ API pour l'app

  window.R = {
    next: function () {
      if (!ready) return;
      if (paged()) {
        if (page < pages - 1) { setPage(page + 1); report(); } else N.boundary(1, C.gen);
      } else {
        var max = scrollMax();
        if (window.scrollY >= max - 2) N.boundary(1, C.gen);
        else { window.scrollTo(0, Math.min(max, window.scrollY + H - 48)); report(); }
      }
    },
    prev: function () {
      if (!ready) return;
      if (paged()) {
        if (page > 0) { setPage(page - 1); report(); } else N.boundary(-1, C.gen);
      } else {
        if (window.scrollY <= 2) N.boundary(-1, C.gen);
        else { window.scrollTo(0, Math.max(0, window.scrollY - H + 48)); report(); }
      }
    },
    go: function (t) {
      if (!ready) return;
      if (t.t === 'hit') setHit(t.o, t.e);
      goTarget(t);
      report();
    },
    restyle: function (style) {
      var keep = cur;
      C.style = style;
      applyStyle();
      // Le zoom du texte s'applique un peu après : on repagine une seconde fois.
      setTimeout(function () { relayout(keep); }, 60);
      setTimeout(function () { relayout(keep); }, 300);
    },
    addHighlight: function (h) { addHighlight(h); measure(); },
    removeHighlight: function (id) { unwrap(String(id)); },
    updateHighlight: function (h) { unwrap(String(h.id)); addHighlight(h); },
    clearHit: function () { unwrap('hit'); },
    selection: function () {
      if (!hasSelection()) return null;
      var r = window.getSelection().getRangeAt(0);
      var a = boundary(r.startContainer, r.startOffset), b = boundary(r.endContainer, r.endOffset);
      if (b <= a) return null;
      return { start: a, end: b, text: r.toString() };
    },
    clearSelection: function () {
      var s = window.getSelection();
      if (s) s.removeAllRanges();
    }
  };

  // ------------------------------------------------------------------ démarrage

  function start() {
    if (C.lang && !document.documentElement.getAttribute('lang')) document.documentElement.setAttribute('lang', C.lang);
    applyStyle();
    index();
    (C.highlights || []).forEach(addHighlight);
    var t = C.target;
    if (t && t.t === 'hit') setHit(t.o, t.e);
    var done = false;
    function go() {
      if (done) return;
      done = true;
      applyStyle();
      measure();
      ready = true;
      goTarget(t);
      // Les dimensions se stabilisent parfois une image plus tard : seconde mesure.
      setTimeout(function () {
        var before = pages;
        measure();
        if (pages !== before) goTarget(t);
        report();
      }, 120);
      N.ready(C.gen);
      report();
    }
    function whenFonts() {
      // Dans les vieux WebView (Chrome < 45), ready est une méthode et non une promesse.
      var r = document.fonts && document.fonts.ready;
      if (typeof r === 'function') r = r.call(document.fonts);
      if (r && typeof r.then === 'function') r.then(go, go); else go();
    }
    if (document.readyState === 'complete') whenFonts();
    else window.addEventListener('load', whenFonts);
    setTimeout(go, 2500); // garde-fou : une image qui ne se charge pas
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start);
  else start();
})();
