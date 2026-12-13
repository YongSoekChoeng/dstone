(function () {
  var here = location.pathname.split('/').pop() || '00.index.html';
  document.querySelectorAll('nav.side li').forEach(function (li) {
    var a = li.querySelector('a');
    if (a.getAttribute('href') === here) {
      li.className = 'on';
      var toc = document.createElement('div');
      toc.className = 'toc';
      document.querySelectorAll('main h2, main h3').forEach(function (h, i) {
        if (!h.id) { h.id = 's' + (i + 1); }
        var l = document.createElement('a');
        l.href = '#' + h.id;
        l.textContent = h.textContent;
        if (h.tagName === 'H3') { l.className = 'h3'; }
        toc.appendChild(l);
      });
      li.appendChild(toc);
    }
  });
  if (location.hash) {
    var target = document.getElementById(decodeURIComponent(location.hash.slice(1)));
    if (target) { setTimeout(function () { target.scrollIntoView(); }, 300); }
  }
  var q = document.getElementById('q'), hits = document.getElementById('hits');
  function search() {
    var v = q.value.trim().toLowerCase();
    hits.textContent = '';
    if (v.length < 2) { return; }
    var found = (window.CLASS_INDEX || []).filter(function (c) {
      return c.n.toLowerCase().indexOf(v) >= 0 || c.m.some(function (m) { return m[0].toLowerCase().indexOf(v) >= 0; });
    });
    found.sort(function (a, b) { return (b.n.toLowerCase().indexOf(v) === 0) - (a.n.toLowerCase().indexOf(v) === 0); });
    found.slice(0, 15).forEach(function (c) {
      var box = document.createElement('div');
      var a = document.createElement('a');
      a.href = '03.package-class-map.html#c-' + c.n;
      a.textContent = c.n;
      box.appendChild(a);
      box.appendChild(document.createTextNode(' · ' + c.p + ' · '));
      var s = document.createElement('a');
      s.href = c.f;
      s.textContent = '소스';
      box.appendChild(s);
      c.m.filter(function (m) { return m[0].toLowerCase().indexOf(v) >= 0; }).slice(0, 4).forEach(function (m) {
        var line = document.createElement('div');
        line.style.cssText = 'border:0;padding:0;margin:0';
        line.textContent = m[0] + '() : ' + m[1] + '행';
        box.appendChild(line);
      });
      hits.appendChild(box);
    });
    if (!found.length) { hits.textContent = '일치하는 클래스나 메소드가 없습니다.'; }
  }
  if (q) { q.addEventListener('input', search); }
  document.querySelectorAll('input.filter').forEach(function (input) {
    input.addEventListener('input', function () {
      var v = input.value.trim().toLowerCase();
      document.querySelectorAll('table.filterable tbody tr').forEach(function (tr) {
        tr.style.display = !v || tr.textContent.toLowerCase().indexOf(v) >= 0 ? '' : 'none';
      });
    });
  });
  if (window.hljs) { document.querySelectorAll('pre code').forEach(function (b) { window.hljs.highlightElement(b); }); }
  document.querySelectorAll('.diagram').forEach(function (d) {
    d.addEventListener('dblclick', function () { d.classList.toggle('zoom'); });
  });
  if (window.mermaid) {
    window.mermaid.initialize({ startOnLoad: false, theme: 'neutral', securityLevel: 'loose', maxTextSize: 200000, flowchart: { useMaxWidth: true, htmlLabels: true }, sequence: { useMaxWidth: true } });
    window.mermaid.run({ querySelector: 'pre.mermaid' }).then(function () { document.body.setAttribute('data-mermaid', 'ok'); })
      .catch(function (e) { document.body.setAttribute('data-mermaid', 'error: ' + (e && e.message ? e.message : JSON.stringify(e))); });
  }
})();
