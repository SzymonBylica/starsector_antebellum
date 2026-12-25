package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;

/**
 * Waits for the vanilla planet-explosion animation to finish, then applies the
 * strike aftermath. Survives a save or a war-end abort of the strike.
 * One script runs per destroyed world.
 */
public class SAWAztlanNukeAftermathScript implements EveryFrameScript {

	protected String marketId = SAWAztlanNukeEffects.MARKET_CHICOMOZTOC;
	protected boolean done;

	public static void ensure() {
		ensure(SAWAztlanNukeEffects.MARKET_CHICOMOZTOC);
		ensure(SAWAztlanNukeEffects.MARKET_CULANN);
	}

	public static void ensure(String marketId) {
		if (marketId == null) return;
		String started = startedFlag(marketId);
		String doneFlag = doneFlag(marketId);
		if (started == null || doneFlag == null) return;
		if (Global.getSector().getMemoryWithoutUpdate().getBoolean(doneFlag)) return;
		if (!Global.getSector().getMemoryWithoutUpdate().getBoolean(started)) return;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (!(script instanceof SAWAztlanNukeAftermathScript) || script.isDone()) continue;
			if (marketId.equals(((SAWAztlanNukeAftermathScript) script).marketId)) return;
		}
		SAWAztlanNukeAftermathScript created = new SAWAztlanNukeAftermathScript();
		created.marketId = marketId;
		Global.getSector().addScript(created);
	}

	protected static String startedFlag(String marketId) {
		if (SAWAztlanNukeEffects.MARKET_CULANN.equals(marketId)) return SAWAztlanNukeEffects.CULANN_MEM_STARTED;
		if (SAWAztlanNukeEffects.MARKET_CHICOMOZTOC.equals(marketId)) return SAWAztlanNukeEffects.MEM_STARTED;
		return null;
	}

	protected static String doneFlag(String marketId) {
		if (SAWAztlanNukeEffects.MARKET_CULANN.equals(marketId)) return SAWAztlanNukeEffects.CULANN_MEM_DONE;
		if (SAWAztlanNukeEffects.MARKET_CHICOMOZTOC.equals(marketId)) return SAWAztlanNukeEffects.MEM_DONE;
		return null;
	}

	@Override
	public boolean isDone() {
		return done;
	}

	@Override
	public boolean runWhilePaused() {
		return false;
	}

	@Override
	public void advance(float amount) {
		if (done) return;
		if (marketId == null) marketId = SAWAztlanNukeEffects.MARKET_CHICOMOZTOC;
		PlanetAPI planet = planet();
		if (planet != null) {
			SAWAztlanNukeEffects.replaceSindriaDescription(planet);
		}
		if (SAWAztlanNukeEffects.explosionRunning(planet)) return;
		SAWAztlanNukeEffects.applyAftermath(marketId);
		done = true;
	}

	protected PlanetAPI planet() {
		SectorEntityToken token = Global.getSector().getEntityById(marketId);
		if (token instanceof PlanetAPI) return (PlanetAPI) token;
		return null;
	}
}
