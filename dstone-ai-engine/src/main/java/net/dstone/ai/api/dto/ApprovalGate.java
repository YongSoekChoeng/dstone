package net.dstone.ai.api.dto;

/**
 * <pre>
 * 실행 화면 위쪽에 그리는 승인 지도의 칸 하나입니다. Workflow 정의의 APPROVAL step마다 하나씩, 정의 순서대로 담습니다.
 * </pre>
 *
 * @param stepId   APPROVAL step의 id입니다.
 * @param name     그 step의 name입니다(흐름 순번 NN- 포함, 없으면 null).
 * @param optional 기본 길(승인을 고르는 길)에서 만나지 않는 승인이면 true입니다. 리뷰 불통과·DDL 반영처럼 경우에 따라서만 옵니다.
 * @param rounds   이 실행에서 이 승인을 결정한 횟수입니다.
 * @param current  지금 이 승인을 기다리고 있으면 true입니다.
 */
public record ApprovalGate(String stepId, String name, boolean optional, int rounds, boolean current) {
}
