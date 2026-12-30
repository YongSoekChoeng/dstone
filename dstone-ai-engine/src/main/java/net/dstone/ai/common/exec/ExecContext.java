package net.dstone.ai.common.exec;

import java.util.HashMap;

import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 지금 스레드가 하고 있는 일(실행 중인 Workflow, step, Agent)을 적어 두는 곳입니다.
 * 스레드마다 자기 것만 보고 고칩니다. 여러 호출이 동시에 돌아도 서로 섞이지 않습니다.
 * 다른 스레드로는 넘어가지 않으므로, 새 스레드에서 일을 시키면 그 스레드에서 다시 넣어야 합니다.
 * </pre>
 */
public class ExecContext extends BaseObject {

	private static final ExecContext INSTANCE = new ExecContext();

	private final ThreadLocal<HashMap<String, Object>> current = new ThreadLocal<HashMap<String, Object>>();

	private ExecContext() {
	}

	public static ExecContext getInstance() {
		return INSTANCE;
	}

	/** 지금 스레드에 적어 둔 것을 모두 지웁니다. 스레드를 돌려쓰므로 일이 끝나면 불러야 합니다. */
	public void removeCurrentContext() {
		this.current.remove();
	}

	public boolean existKey(String key) {
		HashMap<String, Object> context = this.current.get();
		return context != null && context.containsKey(key);
	}

	public void put(String key, Object val) {
		HashMap<String, Object> context = this.current.get();
		if (context == null) {
			context = new HashMap<String, Object>();
			this.current.set(context);
		}
		context.put(key, val);
	}

	public Object get(String key) {
		HashMap<String, Object> context = this.current.get();
		return context == null ? null : context.get(key);
	}

}
