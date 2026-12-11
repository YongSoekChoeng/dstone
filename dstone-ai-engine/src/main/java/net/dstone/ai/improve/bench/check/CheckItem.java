package net.dstone.ai.improve.bench.check;

/**
 * <pre>
 * 확인 항목 하나(AI_BENCH_CHECK 한 줄)입니다.
 * </pre>
 *
 * @param seq      묶음 안의 순서
 * @param kind     HTTP / SQL / FRONTEND_BUILD / MANUAL
 * @param name     결과 화면에 보일 이름
 * @param specJson 확인 내용(JSON 글자)
 */
public record CheckItem(int seq, String kind, String name, String specJson) {
}
