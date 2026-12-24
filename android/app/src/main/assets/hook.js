(function () {
  if (window.__idmHook) return;
  window.__idmHook = 1;
  function send(u, t, h) {
    try {
      if (t && t.length < 3000000 && (t.indexOf('http') >= 0 || t.indexOf('#EXTM3U') === 0 || /\.m3u8/i.test(String(u)))) IDMBridge.onJson(String(u), t, h || '');
    } catch (e) {}
  }
  function hdrs(h) {
    var s = '';
    try {
      if (!h) return s;
      if (typeof h.forEach === 'function' && !Array.isArray(h)) {
        h.forEach(function (v, k) { s += k + ': ' + v + '\n'; });
      } else if (Array.isArray(h)) {
        h.forEach(function (p) { s += p[0] + ': ' + p[1] + '\n'; });
      } else {
        for (var k in h) s += k + ': ' + h[k] + '\n';
      }
    } catch (e) {}
    return s;
  }
  function abs(u) { try { return new URL(String(u), location.href).href; } catch (e) { return String(u); } }
  function media(u) { try { if (window.IDMBridge && IDMBridge.onMedia) IDMBridge.onMedia(abs(u)); } catch (e) {} }
  try {
    ['loadstart', 'loadedmetadata', 'playing'].forEach(function (ev) {
      document.addEventListener(ev, function (e) {
        var t = e.target;
        if (t && (t.tagName === 'VIDEO' || t.tagName === 'AUDIO')) {
          var s = t.currentSrc || t.src;
          if (s && s.indexOf('http') === 0) media(s);
          if (ev === 'playing' && t.__s !== (s || '')) {
            t.__s = s || '';
            try { if (window.IDMBridge && IDMBridge.onPlaying) IDMBridge.onPlaying(); } catch (e) {}
          }
        }
      }, true);
    });
  } catch (e) {}
  var of = window.fetch;
  if (of) {
    window.fetch = function (i, init) {
      var u = (typeof i === 'string') ? i : (i && i.url);
      var h = hdrs((init && init.headers) || (i && i.headers));
      return of.apply(this, arguments).then(function (r) {
        try {
          var c = (r.headers && r.headers.get('content-type')) || '';
          if (/^(video|audio)\//i.test(c) && u) media(u);
          if (/json|text|mpegurl/i.test(c) || /\.m3u8/i.test(String(u))) r.clone().text().then(function (t) { send(u, t, h); });
        } catch (e) {}
        return r;
      });
    };
  }
  var xo = XMLHttpRequest.prototype.open, xs = XMLHttpRequest.prototype.send, xh = XMLHttpRequest.prototype.setRequestHeader;
  XMLHttpRequest.prototype.open = function (m, u) { this.__u = u; this.__h = ''; return xo.apply(this, arguments); };
  XMLHttpRequest.prototype.setRequestHeader = function (k, v) { this.__h = (this.__h || '') + k + ': ' + v + '\n'; return xh.apply(this, arguments); };
  XMLHttpRequest.prototype.send = function () {
    var x = this;
    x.addEventListener('load', function () {
      try {
        var c = x.getResponseHeader('content-type') || '';
        if (/^(video|audio)\//i.test(c) && x.__u) media(x.__u);
        if ((/json|text|mpegurl/i.test(c) || /\.m3u8/i.test(String(x.__u))) && (x.responseType === '' || x.responseType === 'text')) send(x.__u, x.responseText, x.__h);
      } catch (e) {}
    });
    return xs.apply(this, arguments);
  };
})();
