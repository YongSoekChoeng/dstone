package net.dstone.ai.runtime.workflow.file;

import java.time.Instant;

/**
 * <pre>
 * step이 파일을 쓰기 전의 모습 하나입니다(AI_WORKFLOW_EXECUTION_FILE_BACKUP 한 행). 되감기가 이것으로 파일을 되돌립니다.
 *
 * 내용(CONTENT)은 무거워서 여기에 담지 않고, 되돌릴 때만 저장소에서 따로 꺼냅니다.
 * </pre>
 *
 * @param stepId       파일을 쓴 step의 id
 * @param historyIndex 쓸 때까지 실행 기록에 쌓인 줄 수. 되감기 구간(기록의 몇 번째 줄부터)과 견줍니다
 * @param path         파일 경로(FileAccessRule.normalize()로 다듬은 값)
 * @param beforeHash   쓰기 전 내용의 해시. 없던 파일이면 ABSENT, 담지 못했으면 null
 * @param skipReason   담지 못한 이유(담았으면 null)
 * @param afterHash    이 step이 마지막으로 쓴 뒤의 해시(지웠으면 ABSENT, 모르면 null). 그 뒤에 누가 고쳤는지 가립니다
 * @param createdAt    처음 담은 시각
 * @param updatedAt    afterHash를 마지막으로 바꾼 시각
 */
public record WorkFlowFileBackup(String stepId, int historyIndex, String path, String beforeHash, String skipReason, String afterHash,
	Instant createdAt, Instant updatedAt) {

	/** 파일이 없다는 뜻의 해시 값입니다. */
	public static final String ABSENT = "-";

}
