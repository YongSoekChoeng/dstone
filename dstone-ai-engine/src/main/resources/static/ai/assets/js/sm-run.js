/**
 * SM 요청에 딸린 실행 한 건의 화면(ai/sm/run.html?from=design&requestId=…&executionId=…)입니다.
 * 실행 상세(진행 기록, 문서, 결정, 되감기, 결과 받기)는 workflow-admin.js가 그리고, 여기서는 요청 정보와 오가는 길을 맡습니다.
 * 결정을 보내면 온 목록(검토 / 설계 / 개발)으로 돌아갑니다. 할 수 있는 일은 서버(SmAccessPolicy)가 정합니다.
 */
document.addEventListener("DOMContentLoaded", function () {

	var Sm = DstoneSm;
	var el = Sm.el;
	var PAGES = { ops: "/ai/sm/ops-review.html", design: "/ai/sm/ops-design.html", dev: "/ai/sm/dev.html" };

	var params = new URLSearchParams(location.search);
	var requestId = params.get("requestId") || "";
	var executionId = params.get("executionId") || "";
	var page = PAGES.hasOwnProperty(params.get("from")) ? PAGES[params.get("from")] : PAGES.design;
	var listUrl = page + "?id=" + encodeURIComponent(requestId);
	var app = document.getElementById("sm-app");

	// 왼쪽 메뉴에서 온 화면을 고른 것으로 보이게 한다
	document.body.setAttribute("data-menu", page);

	Promise.all([Sm.api("GET", Sm.requestPath(requestId)), DstoneConsole.session()]).then(function (results) {
		var view = results[0];
		var request = view.request;
		var run = (view.runs || []).filter(function (one) { return one.executionId === executionId; })[0];
		if (!run) {
			throw new Error("이 요청의 실행이 아닙니다.");
		}
		Sm.fill(app, el("div", { "class": "ai-panel" }, [
			el("div", { "class": "sm-between" }, [el("h3", {}, [request.requestId + " · " + request.title + " ", Sm.statusTag(request.status, true)]),
				el("a", { "class": "cs-btn", href: listUrl, text: "목록으로" })]),
			el("div", { "class": "sm-muted", text: (run.runType === "REVIEW" ? "검토용 분석" : "설계·개발 실행") + "  ·  대상 시스템 "
				+ (request.projectName || request.projectId) + "  ·  설계자 " + (request.architectName || "-") + "  ·  개발자 " + (request.developerName || "-") }),
			Sm.stageBar(request.status)]));
		document.getElementById("workflow-admin-approver").value = results[1].userId || "";
		DstoneAiWorkflowAdmin.init({
			detailOnly: true,
			executionId: executionId,
			onDecided: function () {
				location.href = listUrl + "&decided=1";
			}
		});
	}).catch(function (error) {
		Sm.fill(app, el("div", { "class": "ai-panel" }, [el("p", { text: error.message }), el("a", { "class": "cs-btn", href: page, text: "목록으로" })]));
	});
});
