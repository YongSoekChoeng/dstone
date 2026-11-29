package net.dstone.ai.tools.build.testserver;

import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.Set;

/**
 * <pre>
 * 동시에 띄울 테스트 서버의 자리입니다.
 *
 * - 서버를 띄우기 전에 자리를 먼저 잡고, 서버를 내리면(또는 띄우지 못하면) 돌려줍니다. 띄우는 동안에도 자리를 센 것이라 상한을 넘지 않습니다.
 * - 자리가 없으면 먼저 온 순서대로 기다립니다.
 * - 맨 앞에서 기다리는 쪽은 쉬고 있는 서버(승인 대기·일시정지)를 하나 내려 달라고 합니다(Reclaimer).
 * </pre>
 */
public class TestServerSlots {

	/** 쉬고 있는 서버를 내려 자리를 만드는 쪽입니다. */
	public interface Reclaimer {
		/** 쉬는 서버 하나를 내렸으면(그 자리는 release로 돌려받음) true, 내릴 것이 없으면 false. */
		boolean reclaimOne();
	}

	private static final long POLL_MILLIS = 1000L;

	/** 자리를 잡은 키 */
	private final Set<String> held = new LinkedHashSet<String>();
	/** 기다리는 순서 */
	private final LinkedList<Object> waiting = new LinkedList<Object>();

	/**
	 * <pre>
	 * 자리를 잡습니다. 이미 잡은 키면 바로 true입니다.
	 * </pre>
	 *
	 * @param key           자리를 쓸 서버의 키
	 * @param max           동시 서버 상한
	 * @param timeoutMillis 기다리는 시간
	 * @param reclaimer     자리가 없을 때 쉬는 서버를 내리는 쪽
	 * @return 시간 안에 잡았으면 true
	 */
	public boolean acquire(String key, int max, long timeoutMillis, Reclaimer reclaimer) {
		Object ticket = new Object();
		synchronized (this) {
			if (this.held.contains(key)) {
				return true;
			}
			this.waiting.add(ticket);
		}
		long deadline = System.currentTimeMillis() + timeoutMillis;
		try {
			while (true) {
				boolean first;
				synchronized (this) {
					first = this.waiting.getFirst() == ticket;
					if (first && this.held.size() < max) {
						this.held.add(key);
						return true;
					}
				}
				// 서버를 내리는 일은 오래 걸리므로 잠금 밖에서 합니다.
				if (first && reclaimer.reclaimOne()) {
					continue;
				}
				long remaining = deadline - System.currentTimeMillis();
				if (remaining <= 0) {
					return false;
				}
				synchronized (this) {
					try {
						this.wait(Math.min(remaining, POLL_MILLIS));
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						return false;
					}
				}
			}
		} finally {
			synchronized (this) {
				this.waiting.remove(ticket);
				this.notifyAll();
			}
		}
	}

	/** 자리를 돌려줍니다. 잡지 않은 키면 아무것도 하지 않습니다. */
	public synchronized void release(String key) {
		if (this.held.remove(key)) {
			this.notifyAll();
		}
	}

}
