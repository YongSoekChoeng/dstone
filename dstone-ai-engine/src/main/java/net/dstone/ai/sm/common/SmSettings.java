package net.dstone.ai.sm.common;

import java.io.File;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import net.dstone.common.utils.StringUtil;

/**
 * <pre>
 * SM 업무 요청 화면의 설정(application.yml의 dstone.ai.sm.*)입니다.
 * Workflow와 Agent의 이름을 여기서 받으므로, 다른 정의를 쓰려면 설정만 바꿉니다.
 * </pre>
 */
@Component
public class SmSettings {

	@Autowired
	private Environment environment;

	/** 요청 폴더를 두는 곳. 비우면 사용자 홈 아래 */
	public File requestRoot() {
		String root = this.get("request-root", "");
		return StringUtil.isEmpty(root) ? new File(System.getProperty("user.home"), ".dstone-ai-engine/sm-requests") : new File(root);
	}

	public String workflowId() {
		return this.get("workflow-id", "sm-workflow");
	}

	public String interviewAgent() {
		return this.get("interview-agent", "sm-request-interview-agent");
	}

	public String reviewAgent() {
		return this.get("review-agent", "sm-request-review-agent");
	}

	public String questionAgent() {
		return this.get("question-agent", "sm-request-question-agent");
	}

	/** 승인 step의 approverRole 가운데 설계자가 결정하는 값 */
	public String architectRole() {
		return this.get("architect-role", "ARCHITECT");
	}

	/** 승인 step의 approverRole 가운데 개발자가 결정하는 값 */
	public String developerRole() {
		return this.get("developer-role", "DEVELOPER");
	}

	/** 설계자의 결정이 이 글자로 시작하면 개발 단계로 넘어간 것으로 봅니다 */
	public String developDecisionPrefix() {
		return this.get("develop-decision-prefix", "승인(개발진행");
	}

	/** 검토용 실행을 끝낼 때 고르는 결정 */
	public String stopDecision() {
		return this.get("stop-decision", "중지");
	}

	private String get(String key, String fallback) {
		String value = this.environment.getProperty("dstone.ai.sm." + key);
		return StringUtil.isEmpty(value) ? fallback : value.trim();
	}

}
