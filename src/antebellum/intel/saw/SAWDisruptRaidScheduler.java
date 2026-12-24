package antebellum.intel.saw;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.util.IntervalUtil;

import antebellum.AntebellumModPlugin;

/**
 * While the Second AI War is active, starts one random disrupt raid on a 14-day cooldown,
 * rolled within 20% each time.
 * Invalid pairs and pairs that already have a mission are skipped.
 */
public class SAWDisruptRaidScheduler implements EveryFrameScript {

	public static final float INTERVAL_DAYS = 14f;

	protected IntervalUtil interval = SAWCooldown.interval(INTERVAL_DAYS);
	protected boolean done;

	public static void ensure() {
		if (!SecondAIWar.isActive()) return;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWDisruptRaidScheduler) {
				((SAWDisruptRaidScheduler) script).adoptCurrentInterval();
				return;
			}
		}
		Global.getSector().addScript(new SAWDisruptRaidScheduler());
	}

	public static void clear() {
		Global.getSector().removeScriptsOfClass(SAWDisruptRaidScheduler.class);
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
		float days = Global.getSector().getClock().convertToDays(amount);
		interval.advance(days);
		if (!interval.intervalElapsed()) return;
		startRandomRaid();
	}

	protected void startRandomRaid() {
		List<Integer> open = new ArrayList<Integer>();
		for (int i = 0; i < SAWDisruptPlanetPairs.pairCount(); i++) {
			if (SAWDisruptPlanetMission.isPairActive(i)) continue;
			if (!SAWDisruptPlanetPairs.resolve(i).ok) continue;
			open.add(Integer.valueOf(i));
		}
		if (open.isEmpty()) {
			AntebellumModPlugin.log.info("Antebellum: disrupt-planet schedule skipped; no valid idle pair.");
			return;
		}
		int pairIndex = SAWTargetWeights.pickFrom(new Random(), open, SAWDisruptPlanetPairs.WEIGHTS);
		String result = SAWDisruptPlanetMission.spawn(pairIndex);
		AntebellumModPlugin.log.info("Antebellum: disrupt-planet schedule pair " + (pairIndex + 1) + ": " + result);
	}

	protected void adoptCurrentInterval() {
		interval = SAWCooldown.adopt(interval, INTERVAL_DAYS);
	}
}
