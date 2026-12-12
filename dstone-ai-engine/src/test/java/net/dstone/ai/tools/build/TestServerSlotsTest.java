package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import net.dstone.ai.tools.build.testserver.TestServerSlots;

/** 테스트 서버 자리(TestServerSlots)와 힙 상한 설정을 서버 없이 봅니다. */
public class TestServerSlotsTest {

	private static final TestServerSlots.Reclaimer NOTHING = new TestServerSlots.Reclaimer() {
		@Override
		public boolean reclaimOne() {
			return false;
		}
	};

	@Test
	void 상한까지만_잡고_돌려주면_다시_잡는다() {
		TestServerSlots slots = new TestServerSlots();
		assertThat(slots.acquire("a", 2, 0, NOTHING)).isTrue();
		assertThat(slots.acquire("b", 2, 0, NOTHING)).isTrue();
		assertThat(slots.acquire("a", 2, 0, NOTHING)).isTrue();
		assertThat(slots.acquire("c", 2, 0, NOTHING)).isFalse();
		slots.release("a");
		assertThat(slots.acquire("c", 2, 0, NOTHING)).isTrue();
	}

	@Test
	void 자리가_없으면_쉬는_서버를_내려_자리를_만든다() {
		final TestServerSlots slots = new TestServerSlots();
		slots.acquire("idle", 1, 0, NOTHING);
		assertThat(slots.acquire("next", 1, 0, new TestServerSlots.Reclaimer() {
			@Override
			public boolean reclaimOne() {
				slots.release("idle");
				return true;
			}
		})).isTrue();
	}

	@Test
	void 먼저_기다린_쪽이_먼저_잡는다() throws Exception {
		final TestServerSlots slots = new TestServerSlots();
		slots.acquire("holder", 1, 0, NOTHING);
		final List<String> order = Collections.synchronizedList(new ArrayList<String>());
		List<Thread> threads = new ArrayList<Thread>();
		for (final String key : new String[] { "first", "second", "third" }) {
			Thread thread = new Thread(new Runnable() {
				@Override
				public void run() {
					if (slots.acquire(key, 1, 10000, NOTHING)) {
						order.add(key);
						slots.release(key);
					}
				}
			});
			thread.start();
			threads.add(thread);
			// 앞 스레드가 줄을 선 뒤에 다음 스레드를 띄웁니다.
			while (thread.getState() != Thread.State.TIMED_WAITING) {
				Thread.sleep(5L);
			}
		}
		slots.release("holder");
		for (Thread thread : threads) {
			thread.join(10000L);
		}
		assertThat(order).containsExactly("first", "second", "third");
	}

	@Test
	void 힙_상한_설정을_JVM_옵션으로_바꾼다() {
		assertThat(TestServerService.heapOption("1g")).isEqualTo("-Xmx1g");
		assertThat(TestServerService.heapOption(" 768m ")).isEqualTo("-Xmx768m");
		assertThat(TestServerService.heapOption("none")).isEmpty();
		assertThatThrownBy(new org.assertj.core.api.ThrowableAssert.ThrowingCallable() {
			@Override
			public void call() {
				TestServerService.heapOption("1g -Dx=y");
			}
		}).isInstanceOf(IllegalArgumentException.class);
	}

}
