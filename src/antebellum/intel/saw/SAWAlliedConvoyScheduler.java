package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.util.IntervalUtil;

import antebellum.AntebellumModPlugin;

/**
 * While the Second AI War is active, each allied convoy source has its own monthly cooldown.
 * The base cooldown is 30 days, rolled within 20% each time, with a random start offset.
 * A source or destination that is missing or owned by another faction is skipped.
 * No foreign market is substituted. Allied convoys continue during the temporary ceasefire,
 * matching the existing supply fleets.
 */
public class SAWAlliedConvoyScheduler implements EveryFrameScript {

	public static final float INTERVAL_DAYS = 30f;

	protected IntervalUtil[] intervals = startingIntervals(SAWAlliedConvoyMission.SOURCES.length);
	protected boolean done;

	public static void ensure() {
		if (!SecondAIWar.isActive()) return;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWAlliedConvoyScheduler) {
				((SAWAlliedConvoyScheduler) script).adoptCurrentInterval();
				return;
			}
		}
		Global.getSector().addScript(new SAWAlliedConvoyScheduler());
	}

	public static void clear() {
		Global.getSector().removeScriptsOfClass(SAWAlliedConvoyScheduler.class);
	}

	@Override
	public boolean isDone() {
		return done || !SecondAIWar.isActive();
	}

	@Override
	public boolean runWhilePaused() {
		return false;
	}

	@Override
	public void advance(float amount) {
		if (isDone()) {
			done = true;
			return;
		}
		adoptCurrentInterval();
		float days = Global.getSector().getClock().convertToDays(amount);
		String[] sources = SAWAlliedConvoyMission.SOURCES;
		int count = Math.min(intervals.length, sources.length);
		for (int i = 0; i < count; i++) {
			IntervalUtil interval = intervals[i];
			if (interval == null) continue;
			interval.advance(days);
			if (!interval.intervalElapsed()) continue;
			trySpawn(sources[i]);
		}
	}

	protected void adoptCurrentInterval() {
		intervals = adoptIntervals(intervals, SAWAlliedConvoyMission.SOURCES.length);
	}

	protected void trySpawn(String sourceId) {
		if (!SAWAlliedConvoyMission.sourceOwned(sourceId)) {
			AntebellumModPlugin.log.info("Antebellum: allied-convoy schedule skipped; " + SAWLog.marketName(sourceId)
					+ " is not owned by its source faction.");
			return;
		}
		if (!SAWAlliedConvoyMission.destinationOwned(sourceId)) {
			AntebellumModPlugin.log.info("Antebellum: allied-convoy schedule skipped; destination for "
					+ SAWLog.marketName(sourceId)
					+ " is not owned by the receiving faction.");
			return;
		}
		if (SAWAlliedConvoyMission.isSourceActive(sourceId)) {
			AntebellumModPlugin.log.info("Antebellum: allied-convoy schedule skipped; " + SAWLog.marketName(sourceId)
					+ " already has an allied convoy.");
			return;
		}
		if (SAWAlliedConvoyMission.activeCount() >= SAWAlliedConvoyMission.MAX_ACTIVE) {
			AntebellumModPlugin.log.info("Antebellum: allied-convoy schedule skipped; "
					+ SAWAlliedConvoyMission.MAX_ACTIVE + " allied convoys are already active.");
			return;
		}
		String result = SAWAlliedConvoyMission.spawn(sourceId);
		AntebellumModPlugin.log.info("Antebellum: allied-convoy schedule: " + result);
	}

	protected static IntervalUtil[] startingIntervals(int count) {
		IntervalUtil[] intervals = new IntervalUtil[count];
		for (int i = 0; i < count; i++) {
			intervals[i] = SAWCooldown.startingInterval(INTERVAL_DAYS);
		}
		return intervals;
	}

	protected static IntervalUtil[] adoptIntervals(IntervalUtil[] intervals, int count) {
		IntervalUtil[] next = new IntervalUtil[count];
		for (int i = 0; i < count; i++) {
			IntervalUtil current = intervals != null && i < intervals.length ? intervals[i] : null;
			if (SAWCooldown.matches(current, INTERVAL_DAYS)) next[i] = current;
			else next[i] = SAWCooldown.startingInterval(INTERVAL_DAYS);
		}
		return next;
	}
}
