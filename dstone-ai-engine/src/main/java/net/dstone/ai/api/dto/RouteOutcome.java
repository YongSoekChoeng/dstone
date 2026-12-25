package net.dstone.ai.api.dto;

import java.util.List;

/**
 * <pre>
 * 승인 화면에서 결정 하나를 고르면 흐름이 어떻게 가는지 미리 보여 주는 값입니다.
 * 엔진이 Workflow 정의(그래프)와 지난 실행 기록으로 계산합니다. 정의 파일에 따로 적는 것은 없습니다.
 *
 * kind 값
 *   FORWARD  다음 승인으로 넘어가거나 끝까지 갑니다
 *   LOOP     AI가 다시 작업한 뒤 이 승인으로 돌아옵니다
 *   BACK     앞쪽 승인으로 되돌아갑니다
 *   END      바로 끝납니다
 *   FAIL     실패로 끝냅니다(중지)
 * </pre>
 *
 * @param kind             흐름의 모양입니다(위 표).
 * @param target           route가 가리키는 곳(step id, END, FAIL)입니다.
 * @param nextApproval     이 결정 뒤 처음 만나는 승인 step의 id입니다. 승인 없이 끝나면 null입니다.
 * @param nextApprovalName 그 승인 step의 name입니다(흐름 순번 NN- 포함, 없으면 null).
 * @param aiSteps          다음 승인까지 가는 길에서 일할 수 있는 AGENT·SUPERVISOR·ROUTER step의 name 전부입니다(문서를 읽는 TOOL step은 뺍니다).
 * @param partial          true면 갈림길이 있어 aiSteps 가운데 일부만 돌 수 있습니다.
 * @param typicalMinutes   지난 실행에서 이 결정 뒤 다음 승인까지 걸린 시간의 중앙값(분)입니다. 기록이 부족하면 null입니다.
 * @param longMinutes      지난 실행 가운데 오래 걸린 편의 시간(분, 90번째 백분위)입니다. 중앙값과 크게 다를 때만 담고, 아니면 null입니다.
 */
public record RouteOutcome(String kind, String target, String nextApproval, String nextApprovalName, List<String> aiSteps, boolean partial, Integer typicalMinutes, Integer longMinutes) {
}
