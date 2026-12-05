/**
 * 현업요청 검토의 [작업 나누기] 창입니다. DstoneSmSplit.open(요청 번호, 요청서 글, 첨부 목록)
 * 왼쪽에 요청서와 첨부, 오른쪽에 단계표를 두고 도우미 초안을 받아 고친 뒤 저장합니다.
 * 단계의 step 번호는 단계를 가리키는 값입니다. 옮길 때는 목록 순서만 바꾸고, 저장하면 서버가 1부터 다시 매깁니다.
 */
var DstoneSmSplit = (function () {

	var Sm = DstoneSm;
	var el = Sm.el;
	var button = Sm.button;

	function open(requestId, documentText, attachments) {
		var plan = null;
		var revision = 0;
		var saved = null;
		var problems = [];
		var dirty = false;
		var running = false;
		var editor = el("div", {});

		function warnLeave(event) {
			if (dirty) {
				event.preventDefault();
				event.returnValue = "";
			}
		}
		var dialog = Sm.modal("작업 나누기", function () {
			window.removeEventListener("beforeunload", warnLeave);
		}, function () {
			if (running) {
				return confirm("도우미가 초안을 만드는 중입니다. 닫으면 결과를 받을 수 없습니다. 닫으시겠습니까?");
			}
			return !dirty || confirm("저장하지 않은 내용이 있습니다. 닫으시겠습니까?");
		});
		dialog.body.parentNode.classList.add("sm-modal-wide");
		window.addEventListener("beforeunload", warnLeave);

		var source = el("div", { "class": "sm-split-source" }, [
			attachments.length ? el("div", { "class": "sm-field" }, [el("div", { "class": "sm-muted", text: "첨부(화면은 열어서 빠진 기능이 없는지 대조하십시오)" })].concat(
				attachments.map(function (file) {
					return el("div", {}, el("a", { href: "/console/sm/" + Sm.requestPath(requestId, "/attachments/" + file.attachmentId), target: "_blank", text: "📎 " + file.fileName }));
				}))) : null,
			Sm.markdown(documentText)]);
		Sm.fill(dialog.body, el("div", { "class": "sm-split" }, [source, editor]));
		Sm.fill(editor, el("p", { "class": "sm-muted", text: "읽는 중입니다…" }));

		Sm.api("GET", Sm.requestPath(requestId, "/plan")).then(received).catch(function (error) {
			Sm.fill(editor, el("p", { "class": "sm-warn", text: error.message }));
		});

		function received(result) {
			plan = result.plan || empty();
			revision = result.revision;
			saved = result.revision ? result : null;
			problems = result.problems;
			dirty = false;
			render();
		}

		function empty() {
			return { current: "", common: [], features: [], stages: [], excluded: [], businessQuestions: [], itNotes: [] };
		}

		function changed() {
			dirty = true;
		}

		/** 모양이 바뀌는 고침(더하기, 지우기, 옮기기) 뒤에 다시 그린다 */
		function redraw() {
			changed();
			render();
		}

		function input(object, key, label, placeholder) {
			return el("input", { type: "text", value: object[key] || "", "aria-label": label, placeholder: placeholder || label,
				oninput: function () { object[key] = this.value; changed(); } });
		}

		function select(label, options, value, onChange) {
			var box = el("select", { "aria-label": label, onchange: function () { onChange(this.value); } }, options.map(function (one) {
				return el("option", { value: one[0], text: one[1] });
			}));
			box.value = String(value);
			return box;
		}

		function stageOptions() {
			return [["0", "단계 미정"]].concat(plan.stages.map(function (stage, index) {
				return [String(stage.step), (index + 1) + "단계"];
			}));
		}

		function nextId(list, key, prefix) {
			var last = list.reduce(function (max, one) {
				return Math.max(max, parseInt(String(one[key] || "").replace(/\D/g, ""), 10) || 0);
			}, 0);
			return prefix + (last < 9 ? "0" : "") + (last + 1);
		}

		/* ---------- 기능 배정 ---------- */

		function placeOf(id) {
			var stage = plan.stages.filter(function (one) { return one.featureIds.indexOf(id) >= 0; })[0];
			if (stage) {
				return String(stage.step);
			}
			return plan.excluded.some(function (one) { return one.featureId === id; }) ? "excluded" : "none";
		}

		function remove(list, test) {
			for (var i = list.length - 1; i >= 0; i--) {
				if (test(list[i])) {
					list.splice(i, 1);
				}
			}
		}

		function move(id, place) {
			plan.stages.forEach(function (stage) {
				remove(stage.featureIds, function (one) { return one === id; });
			});
			remove(plan.excluded, function (one) { return one.featureId === id; });
			if (place === "excluded") {
				plan.excluded.push({ featureId: id, reason: "" });
			} else if (place !== "none") {
				plan.stages.forEach(function (stage) {
					if (String(stage.step) === place) {
						stage.featureIds.push(id);
					}
				});
			}
		}

		function featureLine(feature) {
			var excluded = plan.excluded.filter(function (one) { return one.featureId === feature.id; })[0];
			var places = plan.stages.map(function (stage, index) { return [String(stage.step), (index + 1) + "단계"]; })
				.concat([["excluded", "만들지 않음"], ["none", "미배정"]]);
			return el("div", { "class": "sm-line" }, [
				input(feature, "name", "기능"),
				feature.screen ? el("span", { "class": "sm-muted", text: feature.screen + (feature.state === "일부" ? " · 일부 있음" : "") }) : null,
				excluded ? input(excluded, "reason", "만들지 않는 사유", "사유(이미 있음이 아니면 현업 확인 필요)") : null,
				select("옮기기", places, placeOf(feature.id), function (place) { move(feature.id, place); redraw(); }),
				button("삭제", function () {
					move(feature.id, "none");
					remove(plan.features, function (one) { return one === feature; });
					redraw();
				}, "link")]);
		}

		function featureLines(ids) {
			return ids.map(function (id) {
				return plan.features.filter(function (one) { return one.id === id; })[0];
			}).filter(Boolean).map(featureLine);
		}

		function addFeature(place) {
			var id = nextId(plan.features, "id", "F-");
			plan.features.push({ id: id, screen: "", name: "", state: "없음" });
			move(id, place);
			redraw();
		}

		/* ---------- 단계 ---------- */

		function stageCard(stage, index) {
			function swap(other) {
				plan.stages[index] = plan.stages[other];
				plan.stages[other] = stage;
				redraw();
			}
			var others = plan.stages.map(function (one, position) {
				if (one === stage) {
					return null;
				}
				var box = el("input", { type: "checkbox", onchange: function () {
					remove(stage.after, function (step) { return step === one.step; });
					if (this.checked) {
						stage.after.push(one.step);
					}
					changed();
				} });
				box.checked = stage.after.indexOf(one.step) >= 0;
				return el("label", {}, [box, " " + (position + 1) + "단계 "]);
			});
			return el("div", { "class": "sm-stage" }, [
				el("div", { "class": "sm-between" }, [
					el("b", { text: (index + 1) + "단계 · 기능 " + stage.featureIds.length + "개" }),
					el("span", {}, [
						button("▲", function () { swap(index - 1); }, "link", index === 0),
						button("▼", function () { swap(index + 1); }, "link", index === plan.stages.length - 1),
						button("단계 삭제", function () {
							plan.stages.splice(index, 1);
							plan.stages.forEach(function (one) { remove(one.after, function (step) { return step === stage.step; }); });
							plan.common.forEach(function (one) { if (one.firstStage === stage.step) { one.firstStage = 0; } });
							plan.businessQuestions.forEach(function (one) { if (one.stage === stage.step) { one.stage = 0; } });
							redraw();
						}, "link")])]),
				el("div", { "class": "sm-line" }, input(stage, "title", "단계 제목", "무엇을 할 수 있게 되는가")),
				el("div", { "class": "sm-line" }, input(stage, "check", "확인 방법", "현업이 눌러서 확인하는 방법")),
				plan.stages.length > 1 ? el("div", { "class": "sm-line sm-muted" }, ["먼저 끝날 단계: "].concat(others)) : null,
				el("div", {}, featureLines(stage.featureIds)),
				button("기능 더하기", function () { addFeature(String(stage.step)); }, "link")]);
		}

		/* ---------- 그리기 ---------- */

		function section(title, rows, addLabel, onAdd) {
			return el("div", { "class": "sm-field" }, [el("h3", { text: title })].concat(rows,
				addLabel ? [button(addLabel, onAdd, "link")] : []));
		}

		function render() {
			var assigned = {};
			plan.stages.forEach(function (stage) { stage.featureIds.forEach(function (id) { assigned[id] = true; }); });
			var excludedIds = plan.excluded.map(function (one) { return one.featureId; });
			excludedIds.forEach(function (id) { assigned[id] = true; });
			var unassigned = plan.features.filter(function (one) { return !assigned[one.id]; });

			var current = el("textarea", { rows: 4, maxlength: 4000, "aria-label": "지금 앱에 있는 것",
				placeholder: "예) 로그인은 구현됨. 상품 목록 화면은 있으나 데이터는 예시. 주문 기능과 관리 화면은 없음.",
				oninput: function () { plan.current = this.value; changed(); } });
			current.value = plan.current || "";

			var make = button(plan.features.length ? "도우미 초안 다시 만들기" : "도우미 초안 만들기", function () {
				if (plan.features.length && !confirm("지금 단계표를 도우미 초안으로 바꿉니다. 직접 고친 내용은 사라집니다(저장하기 전까지 저장된 것은 남습니다).")) {
					return;
				}
				running = true;
				make.disabled = true;
				make.textContent = "만드는 중입니다(1~2분)…";
				Sm.api("POST", Sm.requestPath(requestId, "/split-draft"), { current: plan.current || "" }).then(function (result) {
					running = false;
					adopt(result.draft);
					problems = result.problems;
					redraw();
				}).catch(function (error) {
					running = false;
					Sm.fail(error);
					render();
				});
			}, "plain", running);

			var save = button("저장", function () {
				save.disabled = true;
				Sm.api("PUT", Sm.requestPath(requestId, "/plan"), { plan: plan, revision: revision }).then(function (result) {
					received(result);
					Sm.toast("저장했습니다.");
				}).catch(function (error) {
					save.disabled = false;
					Sm.fail(error);
				});
			}, null, running || !plan.features.length);

			var copy = button("글로 복사", function () {
				navigator.clipboard.writeText(asText()).then(function () { Sm.toast("복사했습니다."); },
					function () { Sm.toast("복사하지 못했습니다."); });
			}, "link", !plan.features.length);

			Sm.fill(editor, [
				el("p", { "class": "sm-muted", text: saved ? "저장: " + (saved.updatedByName || saved.updatedBy) + " · " + Sm.time(saved.updatedAt)
					: "저장한 단계표가 없습니다. 도우미 초안을 만들거나 직접 단계를 더하십시오." }),
				el("div", { "class": "sm-field" }, [el("label", { text: "지금 앱에 있는 것(도우미 초안에 씁니다)" }), current]),
				el("div", { "class": "sm-actions" }, [copy, make, save]),
				problems.length ? el("div", { "class": "sm-warn" }, [el("div", { text: "검사에서 걸린 것(마지막 저장 또는 초안 기준)" }),
					el("ul", {}, problems.map(function (text) { return el("li", { text: text }); }))]) : null,
				section("모든 단계에 걸치는 것", plan.common.map(function (one, index) {
					return el("div", { "class": "sm-line" }, [input(one, "name", "이름"), input(one, "detail", "내용"),
						select("처음 반영할 단계", stageOptions(), one.firstStage || 0, function (value) { one.firstStage = Number(value); changed(); }),
						button("삭제", function () { plan.common.splice(index, 1); redraw(); }, "link")]);
				}), "더하기", function () { plan.common.push({ name: "", detail: "", firstStage: 0 }); redraw(); }),
				section("단계 " + plan.stages.length + "개 · 기능 " + plan.features.length + "개", plan.stages.map(stageCard), "단계 더하기", function () {
					var step = plan.stages.reduce(function (max, one) { return Math.max(max, one.step); }, 0) + 1;
					plan.stages.push({ step: step, title: "", featureIds: [], check: "", after: [], why: "" });
					redraw();
				}),
				unassigned.length ? section("어느 단계에도 없는 기능 " + unassigned.length + "개", unassigned.map(featureLine)) : null,
				section("만들지 않는 것", featureLines(excludedIds), "기능 더하기", function () { addFeature("excluded"); }),
				section("현업에게 물을 것", plan.businessQuestions.map(function (one, index) {
					return el("div", { "class": "sm-stage" }, [
						el("div", { "class": "sm-line" }, [input(one, "text", "질문"),
							select("처음 필요한 단계", stageOptions(), one.stage || 0, function (value) { one.stage = Number(value); changed(); }),
							button("삭제", function () { plan.businessQuestions.splice(index, 1); redraw(); }, "link")]),
						el("div", { "class": "sm-line" }, input(one, "default", "답이 없을 때의 임시안")),
						el("div", { "class": "sm-line" }, input(one, "answer", "받은 답", "현업에게 받은 답(저장하면 적은 사람과 시각이 남습니다)")),
						one.answeredBy ? el("div", { "class": "sm-muted", text: "답 기록: " + one.answeredBy + " · " + Sm.time(one.answeredAt) }) : null]);
				}), "질문 더하기", function () { plan.businessQuestions.push({ text: "", stage: 0, "default": "" }); redraw(); }),
				section("전산 메모", plan.itNotes.map(function (note, index) {
					return el("div", { "class": "sm-line" }, [
						el("input", { type: "text", value: note, "aria-label": "전산 메모", oninput: function () { plan.itNotes[index] = this.value; changed(); } }),
						button("삭제", function () { plan.itNotes.splice(index, 1); redraw(); }, "link")]);
				}), "더하기", function () { plan.itNotes.push(""); redraw(); })]);
		}

		/** 도우미 초안을 단계표로 받는다. 단계에 적힌 없는 번호는 버린다 */
		function adopt(draft) {
			var known = {};
			(draft.features || []).forEach(function (one) { known[one.id] = true; });
			plan = {
				current: plan.current,
				common: draft.common || [],
				features: draft.features || [],
				stages: (draft.stages || []).map(function (stage) {
					stage.featureIds = (stage.featureIds || []).filter(function (id) { return known[id]; });
					stage.after = stage.after || [];
					return stage;
				}),
				excluded: (draft.excluded || []).filter(function (one) { return known[one.featureId]; }),
				businessQuestions: draft.businessQuestions || [],
				itNotes: draft.itNotes || []
			};
		}

		function asText() {
			var names = {};
			plan.features.forEach(function (one) { names[one.id] = one.name; });
			var lines = [];
			plan.common.forEach(function (one) { lines.push("[공통] " + one.name + ": " + one.detail); });
			plan.stages.forEach(function (stage, index) {
				lines.push("", (index + 1) + "단계. " + stage.title);
				stage.featureIds.forEach(function (id) { lines.push("- " + names[id]); });
				lines.push("확인 방법: " + stage.check);
			});
			if (plan.excluded.length) {
				lines.push("", "만들지 않는 것");
				plan.excluded.forEach(function (one) { lines.push("- " + names[one.featureId] + ": " + one.reason); });
			}
			if (plan.businessQuestions.length) {
				lines.push("", "현업에게 물을 것");
				plan.businessQuestions.forEach(function (one) {
					lines.push("- " + one.text + (one.answer ? " → " + one.answer : " (답이 없으면: " + one["default"] + ")"));
				});
			}
			return lines.join("\n").trim();
		}
	}

	return { open: open };
}());
