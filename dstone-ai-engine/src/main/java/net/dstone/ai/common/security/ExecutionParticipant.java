package net.dstone.ai.common.security;

/**
 * 실행 목록에 "관련자"로 보여 줄 사람 한 명입니다.
 *
 * @param role     그 사람의 역할 이름입니다(예: 시작, 현업, 설계자).
 * @param userId   사용자 id입니다.
 * @param userName 사용자 이름입니다(모르면 null).
 */
public record ExecutionParticipant(String role, String userId, String userName) {
}
