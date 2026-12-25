package net.dstone.ai.tools.remediation;

/**
 * <pre>
 * 시험에서 검출을 짧게 만드는 도우미입니다.
 * </pre>
 */
final class Samples {

	private Samples() {
	}

	static Finding.Builder builder(String id, String tool, String rule, String file, Integer line) {
		Finding.Builder b = new Finding.Builder();
		b.id = id;
		b.tool = tool;
		b.rule = rule;
		b.file = file;
		b.line = line;
		b.message = rule + " at " + line;
		b.level = FindingLevel.MEDIUM;
		return b;
	}

	static Finding source(String id, String tool, String rule, String file, String method, Integer line) {
		Finding.Builder b = builder(id, tool, rule, file, line);
		b.methodName = method;
		return b.build();
	}

}
