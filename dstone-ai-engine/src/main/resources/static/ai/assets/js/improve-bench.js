/**
 * 반복 평가 화면(/ai/admin/improve/bench.html). API 는 /console/management/improve/**(BenchRunController, 관리자만).
 * 평가 시작 → 평가 목록 → 고른 평가의 진행 표와 확인 결과(사람이 볼 항목은 여기서 판정) → 두 평가 비교.
 * 도는 평가가 있으면 5초마다 목록과 상세를 다시 읽는다.
 */
(function () {
	var api = DstoneAi.api;
	var esc = DstoneAi.escapeHtml;
	var BASE = "/console/management/improve";

	var projects = [];
	var runs = [];
	var picked = [];        // 비교로 고른 평가 id (최대 2개, 먼저 고른 것이 A)
	var openRunId = null;   // 상세로 연 평가
	var detailCache = {};   // runId -> 상세
	var namesCache = {};    // projectId -> {tasks: {id: title}, groups: {id: {name, taskId, checks: {seq: name}}}}
	var timer = null;

	function $(id) {
		return document.getElementById(id);
	}

	function say(id, text, ok) {
		var el = $(id);
		el.textContent = text || "";
		el.className = "workflow-status" + (text ? (ok ? " mg-ok" : " mg-error") : "");
	}

	function fmtTime(value) {
		if (!value) {
			return "";
		}
		var d = new Date(value);
		if (isNaN(d.getTime())) {
			return String(value);
		}
		function two(n) { return n < 10 ? "0" + n : "" + n; }
		return two(d.getMonth() + 1) + "-" + two(d.getDate()) + " " + two(d.getHours()) + ":" + two(d.getMinutes());
	}

	function fmtMs(ms) {
		if (ms == null) {
			return "";
		}
		var sec = Math.round(ms / 1000);
		if (sec < 60) {
			return sec + "초";
		}
		return Math.floor(sec / 60) + "분 " + (sec % 60) + "초";
	}

	function tokens(row) {
		if (row.promptTokens == null && row.completionTokens == null) {
			return null;
		}
		return (row.promptTokens || 0) + (row.completionTokens || 0);
	}

	function fmtNum(n) {
		return n == null ? "" : String(n).replace(/\B(?=(\d{3})+(?!\d))/g, ",");
	}

	var STATUS_CLASS = { DONE: "im-ok", RUNNING: "im-warn", SCORING: "im-warn", QUEUED: "", WAITING: "", STOPPED: "im-warn", FAILED: "im-bad", ERROR: "im-bad", POLICY_MISS: "im-bad", SKIPPED: "" };
	var STATUS_LABEL = { DONE: "끝남", RUNNING: "도는 중", SCORING: "채점 중", QUEUED: "대기", WAITING: "대기", STOPPED: "멈춤", FAILED: "실패", ERROR: "오류", POLICY_MISS: "정책 없음", SKIPPED: "건너뜀" };

	function badge(status) {
		return "<span class=\"im-badge " + (STATUS_CLASS[status] || "") + "\">" + esc(STATUS_LABEL[status] || status || "") + "</span>";
	}

	// ---------------------------------------------------------------- 시작

	function loadProjects() {
		return api("GET", BASE + "/projects").then(function (list) {
			projects = list || [];
			var html = "";
			for (var i = 0; i < projects.length; i++) {
				var p = projects[i];
				html += "<option value=\"" + esc(p.projectId) + "\">" + esc(p.projectId) + (p.evalDbConfirmedBy ? "" : " (평가 DB 확인 안 됨)") + "</option>";
			}
			$("bn-project").innerHTML = html;
			return projects.length ? loadTasks() : null;
		});
	}

	function loadTasks() {
		var projectId = $("bn-project").value;
		return api("GET", BASE + "/projects/" + encodeURIComponent(projectId) + "/tasks").then(function (tasks) {
			var html = "";
			for (var i = 0; i < (tasks || []).length; i++) {
				var t = tasks[i];
				html += "<label><input type=\"checkbox\" class=\"bn-task\" value=\"" + esc(t.taskId) + "\"" + (t.useYn === "Y" ? "" : " disabled") + " /> " + esc(t.taskId) + " " + esc(t.title || "") + "</label>";
			}
			$("bn-tasks").innerHTML = html || "<span class=\"ai-hint\">과제가 없습니다. 평가 과제 화면에서 만드세요.</span>";
		});
	}

	function startRun(event) {
		event.preventDefault();
		var ids = [];
		var boxes = document.querySelectorAll(".bn-task:checked");
		for (var i = 0; i < boxes.length; i++) {
			ids.push(boxes[i].value);
		}
		var limit = $("bn-limit").value;
		var body = {
			purpose: "BASELINE",
			label: $("bn-label").value,
			projectId: $("bn-project").value,
			taskIds: ids,
			repeat: parseInt($("bn-repeat").value, 10) || 1,
			tokenLimit: limit ? parseInt(limit, 10) : null
		};
		var count = ids.length ? ids.length + "개 과제" : "사용 중인 과제 전부";
		if (!window.confirm(count + "를 " + body.repeat + "회씩 돌립니다. LLM 토큰이 듭니다. 시작할까요?")) {
			return;
		}
		$("bn-start-btn").disabled = true;
		api("POST", BASE + "/runs", body).then(function (answer) {
			say("bn-start-status", "시작했습니다.", true);
			openRunId = answer.runId;
			return loadRuns();
		}).catch(function (e) {
			say("bn-start-status", e.message, false);
		}).then(function () {
			$("bn-start-btn").disabled = false;
		});
	}

	// ---------------------------------------------------------------- 목록

	function loadRuns() {
		return api("GET", BASE + "/runs?limit=50").then(function (list) {
			runs = list || [];
			drawRuns();
			schedule();
			if (openRunId) {
				return openRun(openRunId, true);
			}
			return null;
		}).catch(function (e) {
			say("bn-start-status", "목록을 읽지 못했습니다: " + e.message, false);
		});
	}

	function drawRuns() {
		var html = "";
		for (var i = 0; i < runs.length; i++) {
			var r = runs[i];
			var idx = picked.indexOf(r.runId);
			var live = r.status === "QUEUED" || r.status === "RUNNING";
			html += "<tr class=\"" + (r.runId === openRunId ? "im-picked" : "") + "\">"
				+ "<td><input type=\"checkbox\" class=\"bn-pick\" data-id=\"" + esc(r.runId) + "\"" + (idx >= 0 ? " checked" : "") + " /> " + (idx === 0 ? "A" : (idx === 1 ? "B" : "")) + "</td>"
				+ "<td>" + esc(fmtTime(r.createdAt)) + "</td>"
				+ "<td>" + esc(r.label || r.runId.substring(0, 8)) + "</td>"
				+ "<td>" + esc(r.purpose === "SCORE_ONLY" ? "채점만" : r.purpose) + "</td>"
				+ "<td>" + badge(r.status) + (r.stopReason ? " <span class=\"ai-hint\">" + esc(r.stopReason) + "</span>" : "") + "</td>"
				+ "<td>" + esc(String(r.repeatCount)) + "</td>"
				+ "<td class=\"im-mono\">" + esc(r.definitionSetId || "") + "</td>"
				+ "<td><button type=\"button\" class=\"kn-plain bn-open\" data-id=\"" + esc(r.runId) + "\">보기</button>"
				+ (r.status === "STOPPED" ? " <button type=\"button\" class=\"kn-plain bn-resume\" data-id=\"" + esc(r.runId) + "\">이어서 돌리기</button>" : "")
				+ (r.status === "STOPPED" || r.status === "DONE" ? " <button type=\"button\" class=\"kn-plain bn-rescore\" data-id=\"" + esc(r.runId) + "\">다시 채점</button>" : "")
				+ (live ? " <button type=\"button\" class=\"kn-plain bn-stop\" data-id=\"" + esc(r.runId) + "\">멈추기</button>" : "")
				+ "</td></tr>";
		}
		$("bn-list").innerHTML = html || "<tr><td colspan=\"8\" class=\"ai-hint\">아직 평가가 없습니다.</td></tr>";
		$("bn-count").textContent = runs.length ? "(" + runs.length + "건)" : "";
	}

	function onListClick(event) {
		var t = event.target;
		var id = t.getAttribute && t.getAttribute("data-id");
		if (!id) {
			return;
		}
		if (t.classList.contains("bn-open")) {
			openRun(id, false);
		} else if (t.classList.contains("bn-resume")) {
			api("POST", BASE + "/runs/" + encodeURIComponent(id) + "/resume").then(loadRuns).catch(function (e) { window.alert(e.message); });
		} else if (t.classList.contains("bn-rescore")) {
			api("POST", BASE + "/runs/" + encodeURIComponent(id) + "/rescore").then(loadRuns).catch(function (e) { window.alert(e.message); });
		} else if (t.classList.contains("bn-stop")) {
			api("POST", BASE + "/runs/" + encodeURIComponent(id) + "/stop").then(loadRuns).catch(function (e) { window.alert(e.message); });
		} else if (t.classList.contains("bn-pick")) {
			var at = picked.indexOf(id);
			if (at >= 0) {
				picked.splice(at, 1);
			} else {
				picked.push(id);
				if (picked.length > 2) {
					picked.shift();
				}
			}
			drawRuns();
			drawCompare();
		}
	}

	function schedule() {
		if (timer) {
			window.clearTimeout(timer);
			timer = null;
		}
		for (var i = 0; i < runs.length; i++) {
			if (runs[i].status === "QUEUED" || runs[i].status === "RUNNING") {
				timer = window.setTimeout(loadRuns, 5000);
				return;
			}
		}
	}

	// ---------------------------------------------------------------- 상세

	function names(projectId) {
		if (!projectId) {
			return Promise.resolve({ tasks: {}, groups: {} });
		}
		if (namesCache[projectId]) {
			return Promise.resolve(namesCache[projectId]);
		}
		return Promise.all([api("GET", BASE + "/projects/" + encodeURIComponent(projectId) + "/tasks"), api("GET", BASE + "/projects/" + encodeURIComponent(projectId) + "/groups")]).then(function (both) {
			var out = { tasks: {}, groups: {} };
			(both[0] || []).forEach(function (t) { out.tasks[t.taskId] = t.title; });
			(both[1] || []).forEach(function (g) {
				var checks = {};
				(g.checks || []).forEach(function (c, i) { checks[c.seq != null ? c.seq : i + 1] = c.name; });
				out.groups[g.groupId] = { name: g.name, taskId: g.taskId, checks: checks };
			});
			namesCache[projectId] = out;
			return out;
		});
	}

	function openRun(runId, quiet) {
		return api("GET", BASE + "/runs/" + encodeURIComponent(runId)).then(function (run) {
			detailCache[runId] = run;
			openRunId = runId;
			return names(run.projectId).then(function (n) {
				drawDetail(run, n);
				drawRuns();
				drawCompare();
			});
		}).catch(function (e) {
			if (!quiet) {
				window.alert(e.message);
			}
		});
	}

	/** 한 과제·회차의 확인 결과를 회귀/인수로 센다 */
	function tally(results, taskId, round) {
		var t = { regPass: 0, regTotal: 0, accPass: 0, accTotal: 0, manual: 0, items: [] };
		for (var i = 0; i < results.length; i++) {
			var r = results[i];
			if (r.taskId !== taskId || r.round !== round) {
				continue;
			}
			t.items.push(r);
			if (r.result === "MANUAL_PENDING") {
				t.manual++;
				continue;
			}
			var pass = r.result === "PASS" ? 1 : 0;
			if (r.regression) {
				t.regTotal++;
				t.regPass += pass;
			} else {
				t.accTotal++;
				t.accPass += pass;
			}
		}
		return t;
	}

	function drawDetail(run, n) {
		$("bn-detail-panel").className = "ai-panel";
		$("bn-detail-title").textContent = "평가 상세 - " + (run.label || run.runId.substring(0, 8));
		$("bn-detail-summary").textContent = "상태 " + (STATUS_LABEL[run.status] || run.status) + (run.stopReason ? " (" + run.stopReason + ")" : "") + " · 정의 묶음 " + (run.definitionSetId || "")
			+ " · 시작한 사람 " + (run.createdBy || "") + (run.tokenLimit ? " · 토큰 상한 " + fmtNum(run.tokenLimit) : "");
		var rows = "";
		var boxes = "";
		var results = run.results || [];
		for (var i = 0; i < run.tasks.length; i++) {
			var t = run.tasks[i];
			var c = tally(results, t.taskId, t.round);
			var self = t.selfPass == null && t.selfFail == null && t.selfBlocked == null ? "" : (t.selfPass || 0) + " / " + (t.selfFail || 0) + " / " + (t.selfBlocked || 0);
			rows += "<tr><td>" + esc(t.taskId) + " " + esc(n.tasks[t.taskId] || "") + "</td><td>" + esc(String(t.round)) + "</td><td>" + badge(t.status) + "</td>"
				+ "<td>" + (c.regTotal ? c.regPass + "/" + c.regTotal : "") + "</td><td>" + (c.accTotal ? c.accPass + "/" + c.accTotal : "") + "</td>"
				+ "<td>" + (c.manual ? "<span class=\"im-badge im-warn\">" + c.manual + "건 대기</span>" : "") + "</td>"
				+ "<td>" + esc(self) + "</td><td>" + esc(fmtNum(tokens(t))) + "</td><td>" + esc(fmtMs(t.elapsedMs)) + "</td><td>" + esc(t.message || "") + "</td></tr>";
			if (c.items.length) {
				boxes += "<div class=\"im-result-box\"><strong>" + esc(t.taskId) + " 회차 " + t.round + "</strong>" + drawItems(c.items, n, run.runId) + "</div>";
			}
		}
		$("bn-rows").innerHTML = rows || "<tr><td colspan=\"10\" class=\"ai-hint\">회차가 없습니다.</td></tr>";
		$("bn-results").innerHTML = boxes || "<div class=\"ai-hint\">아직 확인 결과가 없습니다.</div>";
	}

	function drawItems(items, n, runId) {
		var html = "<table class=\"document-list-table wa-table\"><thead><tr><th>묶음</th><th>항목</th><th>결과</th><th>실제 값 / 안내</th><th></th></tr></thead><tbody>";
		for (var i = 0; i < items.length; i++) {
			var r = items[i];
			var group = n.groups[r.groupId] || { name: r.groupId, checks: {} };
			var label = r.result === "MANUAL_PENDING" ? "<span class=\"im-badge im-warn\">사람 확인</span>"
				: "<span class=\"im-badge " + (r.result === "PASS" ? "im-ok" : (r.result === "FAIL" || r.result === "ERROR" ? "im-bad" : "")) + "\">" + esc(r.result) + "</span>";
			var extra = (r.indistinct ? " <span class=\"im-badge im-warn\">개발 전에도 통과함 - 변별력 없음</span>" : "") + (r.judgedBy ? " <span class=\"ai-hint\">" + esc(r.judgedBy) + " 판정</span>" : "");
			var buttons = r.result === "MANUAL_PENDING" || r.judgedBy
				? "<button type=\"button\" class=\"kn-plain bn-judge\" data-v=\"PASS\" data-t=\"" + esc(r.taskId) + "\" data-r=\"" + r.round + "\" data-g=\"" + esc(r.groupId) + "\" data-s=\"" + r.seq + "\">통과</button> "
					+ "<button type=\"button\" class=\"kn-plain bn-judge\" data-v=\"FAIL\" data-t=\"" + esc(r.taskId) + "\" data-r=\"" + r.round + "\" data-g=\"" + esc(r.groupId) + "\" data-s=\"" + r.seq + "\">실패</button>"
				: "";
			html += "<tr><td>" + (r.regression ? "<span class=\"im-badge\">회귀</span> " : "") + esc(group.name || r.groupId) + "</td><td>" + esc(r.seq + ". " + (group.checks[r.seq] || "")) + "</td>"
				+ "<td>" + label + extra + "</td><td class=\"im-mono\">" + esc([r.actual, r.message].filter(function (x) { return x; }).join("\n")) + "</td><td>" + buttons + "</td></tr>";
		}
		return html + "</tbody></table>";
	}

	function onDetailClick(event) {
		var t = event.target;
		if (!t.classList || !t.classList.contains("bn-judge")) {
			return;
		}
		var body = { taskId: t.getAttribute("data-t"), round: parseInt(t.getAttribute("data-r"), 10), groupId: t.getAttribute("data-g"), seq: parseInt(t.getAttribute("data-s"), 10), result: t.getAttribute("data-v") };
		api("POST", BASE + "/runs/" + encodeURIComponent(openRunId) + "/judge", body).then(function () {
			return openRun(openRunId, false);
		}).catch(function (e) {
			window.alert(e.message);
		});
	}

	// ---------------------------------------------------------------- 비교

	/** 평가 하나의 과제별 평균 */
	function perTask(run) {
		var out = {};
		var results = run.results || [];
		for (var i = 0; i < run.tasks.length; i++) {
			var t = run.tasks[i];
			var o = out[t.taskId] || (out[t.taskId] = { rounds: 0, reg: 0, regN: 0, acc: 0, accN: 0, tok: 0, tokN: 0, ms: 0, msN: 0 });
			if (t.status !== "DONE") {
				continue;
			}
			var c = tally(results, t.taskId, t.round);
			o.rounds++;
			o.reg += c.regPass; o.regN += c.regTotal; o.acc += c.accPass; o.accN += c.accTotal;
			if (tokens(t) != null) { o.tok += tokens(t); o.tokN++; }
			if (t.elapsedMs != null) { o.ms += t.elapsedMs; o.msN++; }
		}
		return out;
	}

	function pct(pass, total) {
		return total ? Math.round(pass * 100 / total) + "% (" + pass + "/" + total + ")" : "-";
	}

	function drawCompare() {
		if (picked.length < 2) {
			$("bn-compare-panel").className = "ai-panel im-hidden";
			return;
		}
		var needed = picked.filter(function (id) { return !detailCache[id]; });
		if (needed.length) {
			Promise.all(needed.map(function (id) {
				return api("GET", BASE + "/runs/" + encodeURIComponent(id)).then(function (run) { detailCache[id] = run; });
			})).then(drawCompare);
			return;
		}
		var a = detailCache[picked[0]];
		var b = detailCache[picked[1]];
		var pa = perTask(a);
		var pb = perTask(b);
		var ids = {};
		Object.keys(pa).concat(Object.keys(pb)).forEach(function (k) { ids[k] = true; });
		var rows = "";
		Object.keys(ids).sort().forEach(function (taskId) {
			var x = pa[taskId];
			var y = pb[taskId];
			function avg(o, sum, n, fmt) { return o && o[n] ? fmt(Math.round(o[sum] / o[n])) : "-"; }
			rows += "<tr><td>" + esc(taskId) + "</td>"
				+ "<td>" + esc(x ? pct(x.reg, x.regN) : "-") + "</td><td>" + esc(y ? pct(y.reg, y.regN) : "-") + "</td>"
				+ "<td>" + esc(x ? pct(x.acc, x.accN) : "-") + "</td><td>" + esc(y ? pct(y.acc, y.accN) : "-") + "</td>"
				+ "<td>" + esc(avg(x, "tok", "tokN", fmtNum)) + "</td><td>" + esc(avg(y, "tok", "tokN", fmtNum)) + "</td>"
				+ "<td>" + esc(avg(x, "ms", "msN", fmtMs)) + "</td><td>" + esc(avg(y, "ms", "msN", fmtMs)) + "</td></tr>";
		});
		$("bn-compare-head").textContent = "A: " + (a.label || a.runId.substring(0, 8)) + " (정의 묶음 " + a.definitionSetId + ")  ·  B: " + (b.label || b.runId.substring(0, 8)) + " (정의 묶음 " + b.definitionSetId + ")  — 끝난 회차만 평균으로 셉니다.";
		$("bn-compare-rows").innerHTML = rows || "<tr><td colspan=\"9\" class=\"ai-hint\">비교할 회차가 없습니다.</td></tr>";
		$("bn-compare-panel").className = "ai-panel";
	}

	// ---------------------------------------------------------------- 시작 연결

	$("bn-start-form").addEventListener("submit", startRun);
	$("bn-project").addEventListener("change", loadTasks);
	$("bn-refresh").addEventListener("click", loadRuns);
	$("bn-list").addEventListener("click", onListClick);
	$("bn-results").addEventListener("click", onDetailClick);

	loadProjects().then(loadRuns).catch(function (e) {
		say("bn-start-status", "화면을 준비하지 못했습니다: " + e.message, false);
	});
})();
