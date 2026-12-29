package antebellum.intel.saw;

import java.util.List;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD;

import antebellum.AntebellumModPlugin;

/**
 * Experimental coda for Eochu Bres saturation bombing.
 * After the 10-day saturation succeeds, the mirrors stay for {@link #DAYS} days
 * while the vanilla bombardment glow is replayed on them, then they are removed.
 * Set {@link #ENABLED} to false to restore immediate mirror removal.
 * The rest of the bombing success path does not depend on this script.
 */
public class SAWEochuMirrorBombingScript implements EveryFrameScript {

	/** Flip to false, or delete this class and restore the immediate removal in applyEochu, to drop the experiment. */
	public static final boolean ENABLED = true;
	public static final float DAYS = 3f;
	public static final String MEM_START = "$ante_saw_eochuMirrorBombingStart";
	public static final String MEM_DONE = "$ante_saw_eochuMirrorBombingDone";

	protected boolean done;

	/**
	 * Starts the mirror bombardment if any mirrors remain.
	 * Falls back to immediate removal when the experiment is off or no mirrors are found.
	 */
	public static String beginAfterBombing(MarketAPI market) {
		if (!ENABLED) {
			return SAWStrategicBombingEffects.removePhysicalMirrors(market);
		}
		List<SectorEntityToken> mirrors = SAWStrategicBombingEffects.findPhysicalMirrors(market);
		if (mirrors.isEmpty()) {
			markDone();
			SAWStrategicBombingEffects.applyColdIfMirrorsGone(market);
			return "found no stellar-mirror entities orbiting the planet.";
		}
		MemoryAPI mem = memory();
		if (mem != null) {
			mem.unset(MEM_DONE);
			if (!mem.contains(MEM_START)) {
				mem.set(MEM_START, Long.valueOf(Global.getSector().getClock().getTimestamp()));
			}
		}
		ensure();
		return "started experimental " + (int) DAYS + "-day bombardment of stellar-mirror entities "
				+ describe(mirrors) + ".";
	}

	/** Restarts the coda after a load, or finishes leftover mirrors if the timer already ran out. */
	public static void ensure() {
		if (Global.getSector() == null) return;
		MemoryAPI mem = memory();
		if (mem == null) return;
		if (!ENABLED) {
			if (mem.contains(MEM_START) && !mem.getBoolean(MEM_DONE)) {
				finishNow("experiment disabled");
			}
			return;
		}
		if (mem.getBoolean(MEM_DONE)) {
			removeLeftoverMirrors();
			SAWStrategicBombingEffects.applyColdIfMirrorsGone();
			return;
		}
		if (!mem.contains(MEM_START)) {
			SAWStrategicBombingEffects.applyColdIfMirrorsGone();
			return;
		}
		if (elapsedDays() >= DAYS) {
			finishNow("timer already finished");
			return;
		}
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWEochuMirrorBombingScript && !script.isDone()) return;
		}
		Global.getSector().addScript(new SAWEochuMirrorBombingScript());
	}

	public static void clear() {
		MemoryAPI mem = memory();
		if (mem == null) return;
		mem.unset(MEM_START);
		mem.unset(MEM_DONE);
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
		if (!ENABLED) {
			finishNow("experiment disabled");
			return;
		}
		MarketAPI market = SAWStrategicBombingEffects.findMarket(SAWStrategicBombingEffects.MARKET_EOCHU);
		List<SectorEntityToken> mirrors = SAWStrategicBombingEffects.findPhysicalMirrors(market);
		if (mirrors.isEmpty()) {
			markDone();
			SAWStrategicBombingEffects.applyColdIfMirrorsGone(market);
			done = true;
			return;
		}
		if (elapsedDays() >= DAYS) {
			finishNow("mirror bombardment finished");
			return;
		}
		for (int i = 0; i < mirrors.size(); i++) {
			keepBombardmentVisual(mirrors.get(i));
		}
	}

	protected static void finishNow(String reason) {
		MarketAPI market = SAWStrategicBombingEffects.findMarket(SAWStrategicBombingEffects.MARKET_EOCHU);
		String removed = SAWStrategicBombingEffects.removePhysicalMirrors(market);
		markDone();
		boolean addedCold = SAWStrategicBombingEffects.applyColdIfMirrorsGone(market);
		AntebellumModPlugin.log.info("Antebellum: experimental Eochu Bres mirror bombardment ended ("
				+ reason + "); " + removed
				+ (addedCold ? " Added the cold condition." : ""));
		if (Global.getSector() != null) {
			for (EveryFrameScript script : Global.getSector().getScripts()) {
				if (script instanceof SAWEochuMirrorBombingScript) {
					((SAWEochuMirrorBombingScript) script).done = true;
				}
			}
		}
	}

	protected static void removeLeftoverMirrors() {
		MarketAPI market = SAWStrategicBombingEffects.findMarket(SAWStrategicBombingEffects.MARKET_EOCHU);
		List<SectorEntityToken> mirrors = SAWStrategicBombingEffects.findPhysicalMirrors(market);
		if (!mirrors.isEmpty()) {
			SAWStrategicBombingEffects.removePhysicalMirrors(market);
		}
		SAWStrategicBombingEffects.applyColdIfMirrorsGone(market);
	}

	/**
	 * Same glow the planet saturation uses. {@link MarketCMD#addBombardVisual} plays only
	 * while the entity is in the player's current location, and a zero radius would divide by zero.
	 */
	protected static void keepBombardmentVisual(SectorEntityToken mirror) {
		if (mirror == null || mirror.getRadius() <= 0f) return;
		if (bombardmentVisualRunning(mirror)) return;
		MarketCMD.addBombardVisual(mirror);
	}

	protected static boolean bombardmentVisualRunning(SectorEntityToken mirror) {
		if (mirror == null || mirror.getScripts() == null) return false;
		for (EveryFrameScript script : mirror.getScripts()) {
			if (script instanceof MarketCMD.BombardmentAnimation && !script.isDone()) return true;
		}
		return false;
	}

	protected static float elapsedDays() {
		MemoryAPI mem = memory();
		if (mem == null || !mem.contains(MEM_START) || Global.getSector().getClock() == null) return 0f;
		return Global.getSector().getClock().getElapsedDaysSince(mem.getLong(MEM_START));
	}

	protected static void markDone() {
		MemoryAPI mem = memory();
		if (mem == null) return;
		mem.set(MEM_DONE, true);
		mem.unset(MEM_START);
	}

	protected static MemoryAPI memory() {
		if (Global.getSector() == null) return null;
		return Global.getSector().getMemoryWithoutUpdate();
	}

	protected static String describe(List<SectorEntityToken> mirrors) {
		StringBuilder ids = new StringBuilder();
		for (int i = 0; i < mirrors.size(); i++) {
			SectorEntityToken mirror = mirrors.get(i);
			if (i > 0) ids.append(", ");
			ids.append(mirror.getId() != null ? mirror.getId() : mirror.getName());
		}
		return ids.toString();
	}
}
