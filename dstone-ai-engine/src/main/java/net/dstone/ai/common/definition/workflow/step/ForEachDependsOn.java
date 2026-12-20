package net.dstone.ai.common.definition.workflow.step;

import java.util.List;

/**
 * <pre>
 * sequential: true인 forEach에서 항목이 앞 항목에 기대는 것을 적습니다. 기댄 항목이 어긋났으면 LLM을 부르지 않고 건너뜁니다.
 *
 *   dependsOn:
 *     field: needs              # 항목 안의 칸. 앞 항목의 순번(1부터, 쉼표로). 없음·빈칸이면 기대는 것이 없다
 *     require: [done, matched]  # 그 앞 항목의 결과에서 모두 true여야 하는 칸
 * </pre>
 *
 * @param field   항목 안에서 순번을 읽을 칸 이름입니다.
 * @param require 앞 항목의 결과에서 모두 true여야 하는 칸 이름들입니다.
 */
public record ForEachDependsOn(String field, List<String> require) {
}
