package net.dstone.ai.api.dto;

/**
 * <pre>
 * 실행이 어느 정의로 도는지 알려 주는 값입니다.
 * </pre>
 *
 * @param definitionSetId          실행이 고정한 정의 묶음 id입니다(옛 실행은 null).
 * @param definitionVersion        실행이 고정한 Workflow 버전입니다.
 * @param currentDefinitionVersion 지금 등록된 Workflow 버전입니다(지금 정의에 없으면 null).
 * @param definitionLatest         실행의 묶음이 지금 묶음과 같으면 true입니다.
 */
public record DefinitionState(String definitionSetId, String definitionVersion, String currentDefinitionVersion, boolean definitionLatest) {
}
