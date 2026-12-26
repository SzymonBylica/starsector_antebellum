package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.util.IntervalUtil;

import antebellum.AntebellumModPlugin;

/**
 * While the Second AI War is active, each mercenary source faction starts one raid
 * on its own 50-day cooldown, rolled within 20% each time, with a random start offset.
 * The Luddic Church and the Persean League do not share a cooldown.
 * Church hulls fight as the Hegemony. League hulls fight as Tri-Tachyon.
 * A new raid is skipped when 10 mercenary raids are already active.
 * New combat spawns pause while the temporary ceasefire flag is set; a raid already under way continues.
 */
public class SAWMercenaryRaidScheduler implements EveryFrameScript {

	public static final float INTERVAL_DAYS = 50f;

	protected IntervalUtil churchInterval = SAWCooldown.startingInterval(INTERVAL_DAYS);
	protected IntervalUtil leagueInterval = SAWCooldown.startingInterval(INTERVAL_DAYS);
	protected boolean done;

	public static void ensure() {
		if (!SecondAIWar.isActive()) return;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWMercenaryRaidScheduler) {
				((SAWMercenaryRaidScheduler) script).adoptCurrentInterval();
				return;
			}
		}
		Global.getSector().addScript(new SAWMercenaryRaidScheduler());
	}

	public static void clear() {
		Global.getSector().removeScriptsOfClass(SAWMercenaryRaidScheduler.class);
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
		tick(churchInterval, days, Factions.LUDDIC_CHURCH);
		tick(leagueInterval, days, Factions.PERSEAN);
	}

	protected void tick(IntervalUtil interval, float days, String localFactionId) {
		if (interval == null) return;
		interval.advance(days);
		if (!interval.intervalElapsed()) return;
		if (SAWMercenaryRaidMission.activeCount() >= SAWMercenaryRaidMission.MAX_ACTIVE) {
			AntebellumModPlugin.log.info("Antebellum: mercenary-raid schedule skipped; 10 raids are already active.");
			return;
		}
		String result = SAWMercenaryRaidMission.spawnForLocalFaction(localFactionId);
		AntebellumModPlugin.log.info("Antebellum: mercenary-raid schedule " + localFactionId + ": " + result);
	}

	protected void adoptCurrentInterval() {
		if (!SAWCooldown.matches(churchInterval, INTERVAL_DAYS)) {
			churchInterval = SAWCooldown.startingInterval(INTERVAL_DAYS);
		}
		if (!SAWCooldown.matches(leagueInterval, INTERVAL_DAYS)) {
			leagueInterval = SAWCooldown.startingInterval(INTERVAL_DAYS);
		}
	}
}
