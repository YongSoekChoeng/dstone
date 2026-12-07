/**
 * SM 화면의 도우미가 같이 쓰는 모양입니다. 요청서 작성(sm-request.js)과 검토·설계·개발(sm-assist.js)의 도우미가
 * 같은 머리말, 말풍선, 예시 단추, 대기 표시, 입력칸을 쓰게 해 어느 화면에서나 같은 방법으로 쓰게 합니다.
 *
 * 공통 규칙: 도우미는 사람이 부탁할 때만 일한다. Enter는 보내기, Shift+Enter는 줄바꿈. 답을 만드는 동안에는 입력을 막는다.
 * 예시 단추는 바로 보내지 않고 입력칸에 채워, 고쳐서 보낼 수 있게 한다.
 */
var DstoneSmHelper = (function () {

	var Sm = DstoneSm;
	var el = Sm.el;
	var button = Sm.button;

	/** 머리말: 이름, 지금 단계, 도와줄 수 있는 일 한 줄. action은 오른쪽 위 단추(없으면 null) */
	function head(subtitle, intro, action, when) {
		return el("div", { "class": "sm-helper-head" }, [
			el("div", { "class": "sm-between" }, [
				el("div", {}, [el("h3", { text: "도우미" }), subtitle ? el("span", { "class": "sm-tag sm-tag-info", text: subtitle }) : null]),
				action]),
			el("p", { "class": "sm-muted", text: intro }),
			when ? el("p", { "class": "sm-when", text: when }) : null]);
	}

	/** 눌러서 쓰는 예시 말. onPick(글)이 입력칸에 채운다. 없으면 null */
	function examples(label, list, onPick, disabled) {
		if (!list || !list.length) {
			return null;
		}
		return el("div", { "class": "sm-examples" }, [el("span", { "class": "sm-muted", text: label })].concat(list.map(function (text) {
			return button(text, function () { onPick(text); }, "plain", disabled);
		})));
	}

	/** 도우미가 일하는 중이라는 말. 도는 표시는 크기가 고정이라 화면이 흔들리지 않는다 */
	function waiting(text) {
		return el("div", { "class": "sm-msg sm-wait", role: "status" }, [el("span", { "class": "sm-spinner", "aria-hidden": "true" }), text]);
	}

	/** 내가 한 말 */
	function mine(body, title) {
		return el("div", { "class": "sm-msg sm-me", title: title, text: body });
	}

	/** 답을 복사하는 단추. 복사를 지원하지 않는 환경이면 null */
	function copyButton(text, done) {
		if (!navigator.clipboard) {
			return null;
		}
		return button("복사", function () {
			navigator.clipboard.writeText(text).then(function () {
				Sm.toast(done || "복사했습니다.");
			}).catch(function () {
				Sm.toast("복사하지 못했습니다. 글을 드래그해 복사해 주세요.");
			});
		}, "link");
	}

	/**
	 * 입력칸과 [보내기].
	 *
	 * @param settings {value, waiting, placeholder, maxlength, onInput(글), onSend(글), lead(왼쪽 단추), above(입력칸 위 요소들), onPaste(event)}
	 * @return {node, area}
	 */
	function composer(settings) {
		var area = el("textarea", { rows: 4, value: settings.value || "", "aria-label": "도우미에게 할 말", maxlength: settings.maxlength || 4000,
			disabled: settings.waiting,
			placeholder: settings.waiting ? "도우미가 답을 만드는 중입니다. 답이 오면 입력할 수 있습니다." : settings.placeholder,
			oninput: function () { settings.onInput(area.value); },
			onpaste: settings.onPaste,
			onkeydown: function (event) {
				// 한글을 조합하는 중의 Enter는 글자를 마치는 것이라 보내지 않는다
				if (event.key === "Enter" && !event.shiftKey && !event.isComposing) {
					event.preventDefault();
					settings.onSend(area.value);
				}
			} });
		var send = button(settings.waiting ? "답 기다리는 중" : "보내기", function () { settings.onSend(area.value); }, null, settings.waiting);
		var node = el("div", { "class": "sm-composer" + (settings.waiting ? " sm-composer-wait" : "") }, (settings.above || []).concat([
			area,
			// 입력칸이 대화 창 폭을 다 쓰도록 단추는 아래 줄에 둔다
			el("div", { "class": "sm-composer-foot" }, [settings.lead, el("span", { "class": "sm-muted sm-keys", text: "Enter 보내기 · Shift+Enter 줄바꿈" }), send])]));
		return { node: node, area: area };
	}

	return { head: head, examples: examples, waiting: waiting, mine: mine, copyButton: copyButton, composer: composer };
})();
