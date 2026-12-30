package net.dstone.ai.common.exec;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

/** 여러 스레드가 동시에 써도 저마다 자기가 넣은 것만 보는지 봅니다. */
class ExecContextTest {

	@Test
	void 동시에_써도_서로_섞이거나_사라지지_않는다() throws Exception {
		final int threads = 16;
		final CyclicBarrier start = new CyclicBarrier(threads);
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		try {
			List<Callable<Boolean>> jobs = new ArrayList<Callable<Boolean>>();
			for (int i = 0; i < threads; i++) {
				final Integer mine = Integer.valueOf(i);
				jobs.add(new Callable<Boolean>() {
					@Override
					public Boolean call() throws Exception {
						start.await();
						boolean kept = true;
						for (int round = 0; round < 2000; round++) {
							ExecContext.getInstance().put("key", mine);
							kept = kept && mine.equals(ExecContext.getInstance().get("key"));
							ExecContext.getInstance().removeCurrentContext();
							kept = kept && !ExecContext.getInstance().existKey("key");
						}
						return Boolean.valueOf(kept);
					}
				});
			}
			for (Future<Boolean> done : pool.invokeAll(jobs)) {
				assertThat(done.get()).isTrue();
			}
		} finally {
			pool.shutdownNow();
		}
	}

	@Test
	void 넣은_것이_없어도_지우고_읽을_수_있다() {
		ExecContext.getInstance().removeCurrentContext();
		ExecContext.getInstance().removeCurrentContext();
		assertThat(ExecContext.getInstance().get("key")).isNull();
	}

}
