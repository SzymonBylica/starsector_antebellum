package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.util.IntervalUtil;

import antebellum.AntebellumModPlugin;

/**
 * While the Second AI War is active, each supply destination has its own cooldown.
 * The base cooldown is 40 days, rolled within 20% each time, so several fleets can travel at once.
 * A destination that is missing or owned by another faction is skipped. No foreign market is substituted.
 */
public class SAWSupplyFleetScheduler implements EveryFrameScript {

	public static final float INTERVAL_DAYS = 40f;

	protected IntervalUtil[] hegemonyIntervals = startingIntervals(SAWSupplyFleetMission.HEG_DESTINATIONS.length);
	protected IntervalUtil[] triTachyonIntervals = startingIntervals(SAWSupplyFleetMission.TT_DESTINATIONS.length);
	protected boolean done;

	public static void ensure() {
		if (!SecondAIWar.isActive()) return;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWSupplyFleetScheduler) {
				((SAWSupplyFleetScheduler) script).adoptCurrentInterval();
				return;
			}
		}
		Global.getSector().addScript(new SAWSupplyFleetScheduler());
	}

	public static void clear() {
		Global.getSector().removeScriptsOfClass(SAWSupplyFleetScheduler.class);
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
		tickFaction(hegemonyIntervals, days, Factions.HEGEMONY, "hegemony", SAWSupplyFleetMission.HEG_DESTINATIONS);
		tickFaction(triTachyonIntervals, days, Factions.TRITACHYON, "tritachyon", SAWSupplyFleetMission.TT_DESTINATIONS);
	}

	protected void adoptCurrentInterval() {
		hegemonyIntervals = adoptIntervals(hegemonyIntervals, SAWSupplyFleetMission.HEG_DESTINATIONS.length);
		triTachyonIntervals = adoptIntervals(triTachyonIntervals, SAWSupplyFleetMission.TT_DESTINATIONS.length);
	}

	protected void tickFaction(IntervalUtil[] intervals, float days, String factionId, String token, String[] destinations) {
		if (intervals == null || destinations == null) return;
		int count = Math.min(intervals.length, destinations.length);
		for (int i = 0; i < count; i++) {
			IntervalUtil interval = intervals[i];
			if (interval == null) continue;
			interval.advance(days);
			if (!interval.intervalElapsed()) continue;
			trySpawn(factionId, token, destinations[i]);
		}
	}

	protected void trySpawn(String factionId, String token, String destId) {
		if (!SAWSupplyFleetMission.destinationOwned(destId, factionId)) {
			AntebellumModPlugin.log.info("Antebellum: supply-fleet schedule skipped; " + SAWLog.marketName(destId)
					+ " is not owned by " + factionId + ".");
			return;
		}
		if (SAWSupplyFleetMission.isDestinationActive(destId)) {
			AntebellumModPlugin.log.info("Antebellum: supply-fleet schedule skipped; " + SAWLog.marketName(destId)
					+ " already has a supply fleet.");
			return;
		}
		if (SAWSupplyFleetMission.activeCount(factionId) >= SAWSupplyFleetMission.MAX_ACTIVE) {
			AntebellumModPlugin.log.info("Antebellum: supply-fleet schedule skipped; "
					+ SAWSupplyFleetMission.MAX_ACTIVE + " " + factionId + " supply fleets are already active.");
			return;
		}
		String result = SAWSupplyFleetMission.spawn(token + " " + destId);
		AntebellumModPlugin.log.info("Antebellum: supply-fleet schedule: " + result);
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
