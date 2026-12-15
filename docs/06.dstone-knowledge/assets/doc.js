(function () {
  var here = location.pathname.split('/').pop() || '00.index.html';
  document.querySelectorAll('nav.side li').forEach(function (li) {
    var a = li.querySelector('a');
    if (a.getAttribute('href') === here) {
      li.className = 'on';
      if (li.closest('[data-notoc]')) { return; }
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
      // 보고 있는 페이지의 메뉴를 다시 누르면 새로 읽지 않고 서브메뉴만 접거나 편다
      a.addEventListener('click', function (e) {
        if (e.ctrlKey || e.metaKey || e.shiftKey || e.altKey) { return; }
        e.preventDefault();
        toc.style.display = toc.style.display === 'none' ? '' : 'none';
      });
    }
  });
  if (location.hash) {
    var target = document.getElementById(decodeURIComponent(location.hash.slice(1)));
    if (target) { setTimeout(function () { target.scrollIntoView(); }, 300); }
  }
  var q = document.getElementById('cq') || document.getElementById('q'), hits = document.getElementById('hits');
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
    d.addEventListener('dblclick', function () {
      // 크게 보기는 그림의 원래 크기로 편다 (큰 지도도 글자가 읽히게)
      var svg = d.querySelector('pre.mermaid svg');
      var zoom = d.classList.toggle('zoom');
      if (svg && svg.viewBox.baseVal) { svg.style.minWidth = zoom ? svg.viewBox.baseVal.width + 'px' : ''; }
    });
  });
  if (window.mermaid) {
    window.mermaid.initialize({ startOnLoad: false, theme: 'neutral', securityLevel: 'loose', maxTextSize: 200000, flowchart: { useMaxWidth: true, htmlLabels: true }, sequence: { useMaxWidth: true } });
    window.mermaid.run({ querySelector: 'pre.mermaid' }).then(function () { document.body.setAttribute('data-mermaid', 'ok'); })
      .catch(function (e) { document.body.setAttribute('data-mermaid', 'error: ' + (e && e.message ? e.message : JSON.stringify(e))); });
  }
})();
