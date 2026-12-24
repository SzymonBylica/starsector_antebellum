package antebellum.intel.saw;

import com.fs.starfarer.api.util.IntervalUtil;

/**
 * War-mission spawn cooldowns. Each applied cooldown is a fresh roll within 20% of the base.
 * A 20-day cooldown rolls between 16 and 24 days.
 */
public class SAWCooldown {

	public static final float JITTER = 0.20f;

	private SAWCooldown() {
	}

	public static float minDays(float baseDays) {
		return baseDays * (1f - JITTER);
	}

	public static float maxDays(float baseDays) {
		return baseDays * (1f + JITTER);
	}

	public static IntervalUtil interval(float baseDays) {
		return new IntervalUtil(minDays(baseDays), maxDays(baseDays));
	}

	public static boolean matches(IntervalUtil interval, float baseDays) {
		if (interval == null) return false;
		return Math.abs(interval.getMinInterval() - minDays(baseDays)) < 0.001f
				&& Math.abs(interval.getMaxInterval() - maxDays(baseDays)) < 0.001f;
	}

	public static IntervalUtil adopt(IntervalUtil interval, float baseDays) {
		if (matches(interval, baseDays)) return interval;
		return interval(baseDays);
	}

	/**
	 * A new cooldown with a random start offset, so several war missions do not all fire together.
	 * The first wait is a random fraction of the rolled interval.
	 */
	public static IntervalUtil startingInterval(float baseDays) {
		IntervalUtil interval = interval(baseDays);
		offset(interval);
		return interval;
	}

	public static void offset(IntervalUtil interval) {
		if (interval == null) return;
		float duration = interval.getIntervalDuration();
		if (duration <= 0f) return;
		interval.setElapsed(duration * (float) Math.random());
	}
}
