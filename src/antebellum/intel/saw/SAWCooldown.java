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
}
